import 'dart:async';
import 'dart:convert';

import 'package:file_picker/file_picker.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:http/http.dart' as http;
import 'package:http_parser/http_parser.dart';
import 'package:url_launcher/url_launcher.dart';
import 'course_asset_upload_stub.dart'
    if (dart.library.html) 'course_asset_upload_web.dart'
    as browser_upload;
import 'api.dart';
import 'app_state.dart';
import 'models.dart';
import 'session.dart';
import 'theme.dart';
import 'widgets.dart';

/// Uploads and submits support attachments using the support API endpoints.
/// Keeping this separate from the room-upload API ensures support access is
/// authorized against the relevant conversation or ticket.
class SupportMediaApi {
  SupportMediaApi(this.session, {http.Client? client})
    : _client = client ?? http.Client();

  static const _maxBytes = 80 * 1024 * 1024;
  static const _mimeTypes = <String, String>{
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
    '.xlsx': 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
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
  final http.Client _client;

  Future<String> uploadConversationAttachment(
    int conversationId,
    PlatformFile file,
  ) => _upload('api/support/conversations/$conversationId/attachments', file);

  Future<String> uploadTicketAttachment(int ticketId, PlatformFile file) =>
      _upload('api/support/tickets/$ticketId/attachments', file);

  Future<String> uploadAdminTicketAttachment(int ticketId, PlatformFile file) =>
      _upload('api/admin/support/tickets/$ticketId/attachments', file);

  Future<String> _upload(String path, PlatformFile file) async {
    final token = session.token;
    if (token == null || token.isEmpty) {
      throw const ApiException('Sign in to attach files to support messages.');
    }
    final extension = _extension(file.name);
    final mime = _mimeTypes[extension];
    if (mime == null) {
      throw const ApiException(
        'Choose an image, video, PDF, Office document, or audio file.',
      );
    }
    final size = await file.length();
    if (size == null || size <= 0) {
      throw const ApiException('The selected file is empty or unreadable.');
    }
    if (size > _maxBytes) {
      throw const ApiException('Support files must be 80 MB or smaller.');
    }

    final endpoint = Uri.parse('${session.server}$path');
    try {
      if (kIsWeb) {
        final response = await browser_upload.uploadCourseAssetInBrowser(
          endpoint: endpoint,
          token: token,
          fileUri: file.uri,
          filename: file.name,
        );
        return _parseUploadResponse(response.statusCode, response.body);
      }
      final request = http.MultipartRequest('POST', endpoint)
        ..headers['Authorization'] = 'Bearer $token'
        ..files.add(
          http.MultipartFile(
            'file',
            file.readAsByteStream(),
            size,
            filename: file.name,
            contentType: MediaType.parse(mime),
          ),
        );
      final streamed = await _client
          .send(request)
          .timeout(const Duration(minutes: 15));
      final response = await http.Response.fromStream(streamed);
      return _parseUploadResponse(response.statusCode, response.body);
    } on ApiException {
      rethrow;
    } on TimeoutException {
      throw const ApiException(
        'The upload timed out. Check your connection and try again.',
      );
    } catch (error, stackTrace) {
      debugPrint('ATG support attachment upload failed: $error\n$stackTrace');
      throw const ApiException(
        'Could not upload the attachment. Check your connection and try again.',
      );
    }
  }

  String _parseUploadResponse(int statusCode, String body) {
    dynamic decoded;
    try {
      decoded = body.isEmpty ? null : jsonDecode(body);
    } catch (_) {
      decoded = null;
    }
    if (statusCode >= 200 &&
        statusCode < 300 &&
        decoded is Map &&
        decoded['url'] is String) {
      return decoded['url'] as String;
    }
    final message = decoded is Map && decoded['error'] is String
        ? decoded['error'] as String
        : decoded is Map && decoded['message'] is String
        ? decoded['message'] as String
        : 'Could not upload the attachment ($statusCode).';
    throw ApiException(message, statusCode);
  }

  Future<dynamic> _sendJson(String path, Map<String, Object?> body) async {
    final token = session.token;
    if (token == null || token.isEmpty) {
      throw const ApiException('Sign in to send support messages.');
    }
    try {
      final response = await _client
          .post(
            Uri.parse('${session.server}$path'),
            headers: {
              'Authorization': 'Bearer $token',
              'Content-Type': 'application/json',
            },
            body: jsonEncode(body),
          )
          .timeout(const Duration(seconds: 90));
      dynamic decoded;
      try {
        decoded = response.body.isEmpty ? null : jsonDecode(response.body);
      } catch (_) {
        decoded = null;
      }
      if (response.statusCode >= 200 && response.statusCode < 300) {
        return decoded;
      }
      final message = decoded is Map && decoded['error'] is String
          ? decoded['error'] as String
          : 'Request failed (${response.statusCode}).';
      throw ApiException(message, response.statusCode);
    } on ApiException {
      rethrow;
    } on TimeoutException {
      throw const ApiException('The support request timed out. Try again.');
    } catch (error, stackTrace) {
      debugPrint('ATG support message request failed: $error\n$stackTrace');
      throw const ApiException(connectionMessage);
    }
  }

  Future<SupportChatResult> sendConversationMessage(
    int conversationId,
    String text,
    List<String> attachmentUrls,
  ) async {
    final data = await _sendJson(
      'api/support/conversations/$conversationId/messages',
      {'text': text, 'attachmentUrls': attachmentUrls},
    );
    return SupportChatResult.fromJson((data as Map).cast<String, dynamic>());
  }

  Future<SupportMessage> sendTicketMessage(
    int ticketId,
    String text,
    List<String> attachmentUrls, {
    int? replyToMessageId,
  ) async {
    final data = await _sendJson('api/support/tickets/$ticketId/messages', {
      'text': text,
      'attachmentUrls': attachmentUrls,
      if (replyToMessageId != null) 'replyToMessageId': replyToMessageId,
    });
    return SupportMessage.fromJson((data as Map).cast<String, dynamic>());
  }

  Future<SupportMessage> sendAdminTicketReply(
    int ticketId,
    String text, {
    required bool internalNote,
    required List<String> attachmentUrls,
  }) async {
    final data = await _sendJson('api/admin/support/tickets/$ticketId/messages', {
      'text': text,
      'internalNote': internalNote,
      'attachmentUrls': attachmentUrls,
    });
    return SupportMessage.fromJson((data as Map).cast<String, dynamic>());
  }

  static String _extension(String filename) {
    final name = filename.toLowerCase();
    final dot = name.lastIndexOf('.');
    return dot < 0 ? '' : name.substring(dot);
  }
}

class SupportAttachmentList extends StatelessWidget {
  const SupportAttachmentList({super.key, required this.urls});

  final List<String> urls;

  @override
  Widget build(BuildContext context) {
    if (urls.isEmpty) return const SizedBox.shrink();
    return Padding(
      padding: const EdgeInsets.only(top: 7),
      child: Wrap(
        spacing: 8,
        runSpacing: 8,
        children: [for (final url in urls) _SupportAttachment(url: url)],
      ),
    );
  }
}

class SupportQuotedMessageCard extends StatelessWidget {
  const SupportQuotedMessageCard({
    super.key,
    required this.message,
    this.onClear,
  });

  final SupportMessage message;
  final VoidCallback? onClear;

  @override
  Widget build(BuildContext context) {
    return Container(
      margin: const EdgeInsets.only(top: 6, bottom: 6),
      padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 8),
      decoration: BoxDecoration(
        color: AtgColors.primarySoft,
        borderRadius: BorderRadius.circular(8),
        border: const Border(
          left: BorderSide(color: AtgColors.gold, width: 3),
        ),
      ),
      child: Row(
        children: [
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text('Replying to ${message.authorName}', style: AtgText.tiny),
                const SizedBox(height: 2),
                Text(
                  message.text.isEmpty
                      ? message.attachmentUrls.isNotEmpty
                            ? 'Attachment'
                            : 'Message'
                      : message.text,
                  maxLines: 2,
                  overflow: TextOverflow.ellipsis,
                  style: AtgText.bodySmall,
                ),
              ],
            ),
          ),
          if (onClear != null)
            IconButton(
              tooltip: 'Cancel quoted reply',
              visualDensity: VisualDensity.compact,
              onPressed: onClear,
              icon: const Icon(Icons.close, size: 18),
            ),
        ],
      ),
    );
  }
}

class _SupportAttachment extends StatelessWidget {
  const _SupportAttachment({required this.url});

  final String url;

  @override
  Widget build(BuildContext context) {
    final path = Uri.tryParse(url)?.path.toLowerCase() ?? url.toLowerCase();
    final extension = path.contains('.')
        ? path.substring(path.lastIndexOf('.'))
        : '';
    final isImage = const {'.jpg', '.jpeg', '.png', '.webp', '.gif'}
        .contains(extension);
    if (isImage) {
      return InkWell(
        onTap: () => _open(context),
        borderRadius: BorderRadius.circular(10),
        child: ClipRRect(
          borderRadius: BorderRadius.circular(10),
          child: Image.network(
            mediaUrl(url),
            width: 150,
            height: 120,
            fit: BoxFit.cover,
            errorBuilder: (_, _, _) => _fileButton(context),
          ),
        ),
      );
    }
    return _fileButton(context);
  }

  Widget _fileButton(BuildContext context) => OutlinedButton.icon(
    onPressed: () => _open(context),
    icon: const Icon(Icons.attach_file_rounded, size: 18),
    label: ConstrainedBox(
      constraints: const BoxConstraints(maxWidth: 210),
      child: Text(_filename, overflow: TextOverflow.ellipsis, maxLines: 1),
    ),
  );

  String get _filename {
    final segments = Uri.tryParse(url)?.pathSegments ?? const <String>[];
    return segments.isEmpty ? 'Open attachment' : segments.last;
  }

  Future<void> _open(BuildContext context) async {
    try {
      final opened = await launchUrl(
        Uri.parse(mediaUrl(url)),
        mode: LaunchMode.externalApplication,
      );
      if (!opened && context.mounted) {
        showToast(context, 'No app is available to open this attachment.');
      }
    } catch (error, stackTrace) {
      debugPrint('Could not open support attachment: $error\n$stackTrace');
      if (context.mounted) showToast(context, 'Could not open this attachment.');
    }
  }
}
