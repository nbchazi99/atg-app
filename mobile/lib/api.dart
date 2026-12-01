import 'dart:async';
import 'dart:convert';

import 'package:file_picker/file_picker.dart';
import 'package:flutter/foundation.dart';
import 'package:http/http.dart' as http;
import 'package:http_parser/http_parser.dart';
import 'package:image_picker/image_picker.dart';

import 'course_asset_upload_stub.dart'
    if (dart.library.html) 'course_asset_upload_web.dart'
    as browser_upload;
import 'models.dart';
import 'session.dart';

const connectionMessage =
    'Cannot reach the ATG server. Check the server address and that the API is running.';

class ApiException implements Exception {
  const ApiException(this.message, [this.status]);

  final String message;
  final int? status;

  @override
  String toString() => message;
}

class Api {
  Api(this.session);

  static const _maxCourseAssetBytes = 250 * 1024 * 1024;
  static const _maxChatAttachmentBytes = 80 * 1024 * 1024;
  static const _courseAssetMimeTypes = <String, String>{
    '.jpg': 'image/jpeg',
    '.jpeg': 'image/jpeg',
    '.png': 'image/png',
    '.webp': 'image/webp',
    '.gif': 'image/gif',
    '.mp4': 'video/mp4',
    '.webm': 'video/webm',
    '.mov': 'video/quicktime',
    '.m4v': 'video/mp4',
    '.pdf': 'application/pdf',
    '.doc': 'application/msword',
    '.docx': 'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
    '.xls': 'application/vnd.ms-excel',
    '.xlsx':
        'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
    '.ppt': 'application/vnd.ms-powerpoint',
    '.pptx': 'application/vnd.openxmlformats-officedocument.presentationml.presentation',
    '.mp3': 'audio/mpeg',
    '.wav': 'audio/wav',
    '.m4a': 'audio/mp4',
    '.aac': 'audio/aac',
    '.ogg': 'audio/ogg',
    '.opus': 'audio/ogg',
    '.flac': 'audio/flac',
  };

  final Session session;
  final http.Client _client = http.Client();

  List<T> _parseList<T>(dynamic data, T Function(Map<String, dynamic>) parse) {
    if (data is! List) return <T>[];
    return data.map((e) => parse((e as Map).cast<String, dynamic>())).toList();
  }

  Future<dynamic> _send(
    String method,
    String path, {
    Object? body,
    Map<String, String>? query,
  }) async {
    var uri = Uri.parse('${session.server}$path');
    if (query != null && query.isNotEmpty) {
      uri = uri.replace(queryParameters: query);
    }
    final request = http.Request(method, uri);
    final token = session.token;
    if (token != null && token.isNotEmpty) {
      request.headers['Authorization'] = 'Bearer $token';
    }
    if (body != null) {
      request.headers['Content-Type'] = 'application/json';
      request.body = jsonEncode(body);
    }

    http.Response response;
    try {
      final streamed = await _client
          .send(request)
          .timeout(const Duration(seconds: 90));
      response = await http.Response.fromStream(streamed);
    } on ApiException {
      rethrow;
    } catch (error) {
      debugPrint('ATG request failed: $uri -> $error');
      throw const ApiException(connectionMessage);
    }

    dynamic decoded;
    if (response.body.isNotEmpty) {
      try {
        decoded = jsonDecode(response.body);
      } catch (_) {
        decoded = null;
      }
    }

    if (response.statusCode >= 200 && response.statusCode < 300) return decoded;

    if (response.statusCode == 401) {
      final message = method == 'POST' && path == 'api/auth/login'
          ? 'Email or password is incorrect.'
          : 'Your session ended. Sign in again.';
      throw ApiException(message, 401);
    }
    final message = decoded is Map && decoded['error'] is String
        ? decoded['error'] as String
        : 'Request failed (${response.statusCode})';
    throw ApiException(message, response.statusCode);
  }

  Future<AuthResult> login(String email, String password) async {
    final data = await _send('POST', 'api/auth/login', body: {'email': email, 'password': password});
    return AuthResult.fromJson((data as Map).cast<String, dynamic>());
  }

  Future<List<SupportConversation>> supportConversations() async {
    final data = await _send('GET', 'api/support/conversations');
    return _parseList(data, SupportConversation.fromJson);
  }

  Future<SupportConversation> createSupportConversation() async {
    final data = await _send('POST', 'api/support/conversations');
    return SupportConversation.fromJson((data as Map).cast<String, dynamic>());
  }

  Future<SupportConversationDetail> supportConversation(int id) async {
    final data = await _send('GET', 'api/support/conversations/$id');
    return SupportConversationDetail.fromJson((data as Map).cast<String, dynamic>());
  }

  Future<SupportChatResult> sendSupportMessage(
    int conversationId,
    String text, {
    List<String> attachmentUrls = const [],
  }) async {
    final data = await _send(
      'POST',
      'api/support/conversations/$conversationId/messages',
      body: {'text': text, 'attachmentUrls': attachmentUrls},
    );
    return SupportChatResult.fromJson((data as Map).cast<String, dynamic>());
  }

  Future<SupportTicket> createSupportTicket({
    required int conversationId,
    required String contactName,
    required String phone,
    required String email,
    required String preferredContact,
    required String category,
    required String subject,
    required String description,
  }) async {
    final data = await _send(
      'POST',
      'api/support/conversations/$conversationId/tickets',
      body: {
        'contactName': contactName,
        'phone': phone,
        'email': email.trim().isEmpty ? null : email.trim(),
        'preferredContact': preferredContact,
        'category': category,
        'subject': subject,
        'description': description,
      },
    );
    return SupportTicket.fromJson((data as Map).cast<String, dynamic>());
  }

  Future<List<SupportTicket>> supportTickets() async {
    final data = await _send('GET', 'api/support/tickets');
    return _parseList(data, SupportTicket.fromJson);
  }

  Future<SupportTicketDetail> supportTicket(int id) async {
    final data = await _send('GET', 'api/support/tickets/$id');
    return SupportTicketDetail.fromJson((data as Map).cast<String, dynamic>());
  }

  Future<SupportMessage> sendSupportTicketMessage(
    int ticketId,
    String text, {
    List<String> attachmentUrls = const [],
  }) async {
    final data = await _send(
      'POST',
      'api/support/tickets/$ticketId/messages',
      body: {'text': text, 'attachmentUrls': attachmentUrls},
    );
    return SupportMessage.fromJson((data as Map).cast<String, dynamic>());
  }

  Future<SupportTicket> resolveSupportTicket(int id) async {
    final data = await _send('PATCH', 'api/support/tickets/$id/resolve');
    return SupportTicket.fromJson((data as Map).cast<String, dynamic>());
  }

  Future<List<SupportTicket>> adminSupportTickets() async {
    final data = await _send('GET', 'api/admin/support/tickets');
    return _parseList(data, SupportTicket.fromJson);
  }

  Future<SupportTicketDetail> adminSupportTicket(int id) async {
    final data = await _send('GET', 'api/admin/support/tickets/$id');
    return SupportTicketDetail.fromJson((data as Map).cast<String, dynamic>());
  }

  Future<SupportTicket> updateAdminSupportTicket(
    int id, {
    String? status,
    int? assignedAdminId,
    bool clearAssignedAdmin = false,
    String? priority,
  }) async {
    final data = await _send(
      'PATCH',
      'api/admin/support/tickets/$id',
      body: {
        if (status != null) 'status': status,
        if (assignedAdminId != null) 'assignedAdminId': assignedAdminId,
        'clearAssignedAdmin': clearAssignedAdmin,
        if (priority != null) 'priority': priority,
      },
    );
    return SupportTicket.fromJson((data as Map).cast<String, dynamic>());
  }

  Future<SupportMessage> adminSupportReply(
    int ticketId,
    String text, {
    bool internalNote = false,
    List<String> attachmentUrls = const [],
  }) async {
    final data = await _send(
      'POST',
      'api/admin/support/tickets/$ticketId/messages',
      body: {
        'text': text,
        'internalNote': internalNote,
        'attachmentUrls': attachmentUrls,
      },
    );
    return SupportMessage.fromJson((data as Map).cast<String, dynamic>());
  }

  Future<List<SupportKnowledgeEntry>> supportKnowledge() async {
    final data = await _send('GET', 'api/admin/support/knowledge');
    return _parseList(data, SupportKnowledgeEntry.fromJson);
  }

  Future<SupportKnowledgeEntry> saveSupportKnowledge({
    int? id,
    required String title,
    required String category,
    required String content,
    required String keywords,
    required bool active,
  }) async {
    final data = await _send(
      id == null ? 'POST' : 'PUT',
      id == null ? 'api/admin/support/knowledge' : 'api/admin/support/knowledge/$id',
      body: {
        'title': title,
        'category': category,
        'content': content,
        'keywords': keywords,
        'active': active,
      },
    );
    return SupportKnowledgeEntry.fromJson((data as Map).cast<String, dynamic>());
  }

  Future<void> deleteSupportKnowledge(int id) async {
    await _send('DELETE', 'api/admin/support/knowledge/$id');
  }
}
