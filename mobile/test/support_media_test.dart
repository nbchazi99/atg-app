import 'dart:convert';
import 'dart:typed_data';

import 'package:cross_file/cross_file.dart';
import 'package:file_picker/file_picker.dart';
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'package:atg_mobile/api.dart';
import 'package:atg_mobile/session.dart';
import 'package:atg_mobile/support_media.dart';

void main() {
  late Session session;

  setUp(() async {
    SharedPreferences.setMockInitialValues({'token': 'test-token'});
    session = await Session.load();
  });

  test('rejects unsupported attachment extensions before making a request', () async {
    var requests = 0;
    final client = MockClient((request) async {
      requests++;
      return http.Response('{}', 200);
    });
    final media = SupportMediaApi(session, client: client);

    await expectLater(
      media.uploadTicketAttachment(
        42,
        _TestPlatformFile(
          name: 'payload.exe', 
          size: 12, 
          bytes: Uint8List(12),
          ),
      ),
      throwsA(
        isA<ApiException>().having(
          (error) => error.message,
          'message',
          contains('Choose an image'),
        ),
      ),
    );
    expect(requests, 0);
    client.close();
  });

  test('rejects empty attachment files before making a request', () async {
    var requests = 0;
    final client = MockClient((request) async {
      requests++;
      return http.Response('{}', 200);
    });
    final media = SupportMediaApi(session, client: client);

    await expectLater(
      media.uploadTicketAttachment(
        42,
        _TestPlatformFile(
          name: 'empty.pdf', 
          size: 0, 
          bytes: Uint8List(0)),
      ),
      throwsA(
        isA<ApiException>().having(
          (error) => error.message,
          'message',
          contains('empty or unreadable'),
        ),
      ),
    );
    expect(requests, 0);
    client.close();
  });

  test('rejects support attachments larger than 80 MB before upload', () async {
    var requests = 0;
    final client = MockClient((request) async {
      requests++;
      return http.Response('{}', 200);
    });
    final media = SupportMediaApi(session, client: client);

    await expectLater(
      media.uploadTicketAttachment(
        42,
        _TestPlatformFile(
          name: 'large.pdf', 
          size: 80 * 1024 * 1024 + 1),
      ),
      throwsA(
        isA<ApiException>().having(
          (error) => error.message,
          'message',
          contains('80 MB or smaller'),
        ),
      ),
    );
    expect(requests, 0);
    client.close();
  });

  test('uploads a ticket attachment to its authorized endpoint', () async {
    http.BaseRequest? captured;
    final client = MockClient((request) async {
      captured = request;
      return http.Response(jsonEncode({'url': 'https://files.test/doc.pdf'}), 201);
    });
    final media = SupportMediaApi(session, client: client);

    final url = await media.uploadTicketAttachment(
      42,
      _TestPlatformFile(
        name: 'doc.pdf',
        size: 4,
        bytes: Uint8List.fromList([1, 2, 3, 4]),
      ),
    );

    expect(url, 'https://files.test/doc.pdf');
    expect(captured?.method, 'POST');
    expect(captured?.url.path, '/api/support/tickets/42/attachments');
    expect(captured?.headers['Authorization'], 'Bearer test-token');
    expect(captured?.headers['Content-Type'], startsWith('multipart/form-data;'));
    client.close();
  });

  test('sends ticket messages with text and attachment URLs', () async {
    http.Request? captured;
    final client = MockClient((request) async {
      captured = request;
      return http.Response(jsonEncode(_supportMessageJson()), 200);
    });
    final media = SupportMediaApi(session, client: client);

    final message = await media.sendTicketMessage(
      42,
      'Please review this',
      ['https://files.test/evidence.pdf'],
    );

    expect(captured?.url.path, '/api/support/tickets/42/messages');
    expect(captured?.headers['Authorization'], 'Bearer test-token');
    expect(jsonDecode(captured!.body), {
      'text': 'Please review this',
      'attachmentUrls': ['https://files.test/evidence.pdf'],
    });
    expect(message.text, 'Please review this');
    expect(message.attachmentUrls, ['https://files.test/evidence.pdf']);
    client.close();
  });

  test('sends the referenced message id with a quoted ticket reply', () async {
    http.Request? captured;
    final client = MockClient((request) async {
      captured = request;
      return http.Response(
        jsonEncode(_supportMessageJson(replyToMessageId: 17)),
        200,
      );
    });
    final media = SupportMediaApi(session, client: client);

    final message = await media.sendTicketMessage(
      42,
      'Here is the detail',
      const [],
      replyToMessageId: 17,
    );

    expect(jsonDecode(captured!.body), {
      'text': 'Here is the detail',
      'attachmentUrls': [],
      'replyToMessageId': 17,
    });
    expect(message.replyToMessageId, 17);
    client.close();
  });

  test('sends conversation messages with attachment URLs and parses both replies', () async {
    http.Request? captured;
    final client = MockClient((request) async {
      captured = request;
      return http.Response(jsonEncode({
        'conversation': {
          'id': 8,
          'topic': 'Help',
          'status': 'OPEN',
          'messageCount': 2,
        },
        'userMessage': _supportMessageJson(
           text: 'Question',
           attachmentUrls: ['https://files.test/chart.png'],
        ),
        'assistantMessage': _supportMessageJson(
          id: 2,
          authorName: 'ATG AI',
          authorType: 'ASSISTANT',
          text: 'I can help.',
          attachmentUrls: const [],
        ),
        'needsHuman': false,
      }), 200);
    });
    final media = SupportMediaApi(session, client: client);

    final result = await media.sendConversationMessage(
      8,
      'Question',
      ['https://files.test/chart.png'],
    );

    expect(captured?.url.path, '/api/support/conversations/8/messages');
    expect(jsonDecode(captured!.body), {
      'text': 'Question',
      'attachmentUrls': ['https://files.test/chart.png'],
    });
    expect(result.userMessage.attachmentUrls, ['https://files.test/chart.png']);
    expect(result.assistantMessage.text, 'I can help.');
    client.close();
  });

  test('sends admin replies with internal-note state and attachment URLs', () async {
    http.Request? captured;
    final client = MockClient((request) async {
      captured = request;
      return http.Response(jsonEncode(_supportMessageJson(
        text: 'Internal review',
        internalNote: true,
      )), 200);
    });
    final media = SupportMediaApi(session, client: client);

    final message = await media.sendAdminTicketReply(
      42,
      'Internal review',
      internalNote: true,
      attachmentUrls: ['https://files.test/log.txt'],
    );

    expect(captured?.url.path, '/api/admin/support/tickets/42/messages');
    expect(jsonDecode(captured!.body), {
      'text': 'Internal review',
      'internalNote': true,
      'attachmentUrls': ['https://files.test/log.txt'],
    });
    expect(message.internalNote, isTrue);
    client.close();
  });

  testWidgets('renders non-image support attachments by filename', (tester) async {
    await tester.pumpWidget(
      const MaterialApp(
        home: Scaffold(
          body: SupportAttachmentList(
            urls: ['https://files.test/support/evidence.pdf'],
          ),
        ),
      ),
    );

    expect(find.text('evidence.pdf'), findsOneWidget);
    expect(find.byIcon(Icons.attach_file_rounded), findsOneWidget);
  });
}

Map<String, Object?> _supportMessageJson({
  int id = 1,
  int? replyToMessageId,
  String authorName = 'Customer',
  String authorType = 'USER',
  String text = 'Please review this',
  bool internalNote = false,
  List<String> attachmentUrls = const ['https://files.test/evidence.pdf'],
}) => {
  'id': id,
  'conversationId': 8,
  'ticketId': 42,
  'replyToMessageId': replyToMessageId,
  'authorName': authorName,
  'authorType': authorType,
  'text': text,
  'internalNote': internalNote,
  'attachmentUrls': attachmentUrls,
};
base class _TestPlatformFile extends PlatformFile {
  _TestPlatformFile({
    required this.name,
    required this.size,
    Uint8List? bytes,
  }) : _bytes = bytes ?? Uint8List(0);

  @override
  final String name;

  final int size;
  final Uint8List _bytes;

  @override
  Uri get uri => Uri.dataFromBytes(_bytes);

  @override
  XFile get xFile => XFile.fromData(_bytes, name: name);

  @override
  int? lengthSync() => size;

  @override
  Future<int?> length() async => size;

  @override
  Future<Uint8List> readAsBytes() async => _bytes;

  @override
  Stream<Uint8List> readAsByteStream() async* {
    yield _bytes;
  }
}
