import 'package:file_picker/file_picker.dart';
import 'package:flutter/material.dart';

import '../api.dart';
import '../app_state.dart';
import '../models.dart';
import '../responsive.dart';
import '../support_media.dart';
import '../theme.dart';
import '../widgets.dart';

class SupportScreen extends StatefulWidget {
  const SupportScreen({super.key});

  @override
  State<SupportScreen> createState() => _SupportScreenState();
}

class _SupportScreenState extends State<SupportScreen> {
  List<SupportTicket> _tickets = const [];
  bool _loading = true;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    try {
      final tickets = await api.supportTickets();
      if (!mounted) return;
      setState(() {
        _tickets = tickets;
        _loading = false;
      });
    } on ApiException catch (error) {
      if (!mounted) return;
      setState(() => _loading = false);
      showToast(context, error.message);
    }
  }

  Future<void> _fileTicket() async {
    final created = await showDialog<SupportTicket>(
      context: context,
      builder: (_) => const _SupportTicketForm(),
    );
    if (!mounted || created == null) return;
    setState(() {
      _tickets = [created, ..._tickets.where((ticket) => ticket.id != created.id)];
    });
    showToast(context, 'Ticket ${created.ticketNumber} filed');
    await _load();
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: Theme.of(context).scaffoldBackgroundColor,
      body: SafeArea(
        bottom: false,
        child: PageBody(
          maxWidth: 900,
          child: Column(
            children: [
              const DetailHeader(title: 'Help & Support'),
              Expanded(
                child: _loading
                    ? const LoadingBlock()
                    : _ticketList(),
              ),
            ],
          ),
        ),
      ),
    );
  }

  Widget _ticketList() {
    if (_tickets.isEmpty) {
      return ListView(padding: const EdgeInsets.all(16), children: [
        const EmptyState(title: 'No support tickets', message: 'File a request to chat with the ATG support team.', icon: Icons.confirmation_number_outlined),
        const SizedBox(height: 14),
        OutlinedButton.icon(onPressed: _fileTicket, icon: const Icon(Icons.add), label: const Text('File a support ticket')),
      ]);
    }
    return RefreshIndicator(onRefresh: _load, child: ListView(physics: const AlwaysScrollableScrollPhysics(), padding: const EdgeInsets.fromLTRB(16, 4, 16, 24), children: [
      Padding(
        padding: const EdgeInsets.only(bottom: 14),
        child: FilledButton.icon(
          onPressed: _fileTicket,
          icon: const Icon(Icons.add),
          label: const Text('File a support ticket'),
        ),
      ),
      for (final ticket in _tickets)
        Padding(padding: const EdgeInsets.only(bottom: 8), child: SurfaceCard(padding: const EdgeInsets.all(14),
          onTap: () async { await Navigator.of(context).push(MaterialPageRoute(builder: (_) => SupportTicketScreen(ticket: ticket))); if (mounted) await _load(); },
          child: Row(children: [
            Icon(Icons.confirmation_number_outlined, color: AtgColors.gold), const SizedBox(width: 10),
            Expanded(child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
              Text(ticket.subject, style: AtgText.h3), const SizedBox(height: 3),
              Text('${ticket.ticketNumber} · ${ticket.status.replaceAll('_', ' ')}', style: AtgText.small),
            ])),
            const Icon(Icons.chevron_right_rounded),
          ]),
        )),
    ]));
  }
}

class SupportTicketScreen extends StatefulWidget {
  const SupportTicketScreen({super.key, required this.ticket});
  final SupportTicket ticket;
  @override
  State<SupportTicketScreen> createState() => _SupportTicketScreenState();
}

class _SupportTicketScreenState extends State<SupportTicketScreen> {
  final _reply = TextEditingController();
  final _replyFocus = FocusNode();
  final _media = SupportMediaApi(session);
  final List<String> _attachments = [];
  SupportTicketDetail? _detail;
  SupportMessage? _replyTo;
  bool _busy = false;
  bool _uploading = false;

  @override
  void initState() { super.initState(); _load(); }
  @override
  void dispose() {
    _reply.dispose();
    _replyFocus.dispose();
    super.dispose();
  }

  Future<void> _load() async {
    try {
      final detail = await api.supportTicket(widget.ticket.id);
      if (mounted) setState(() => _detail = detail);
    } on ApiException catch (error) {
      if (mounted) showToast(context, error.message);
    }
  }

  Future<void> _pickAttachment() async {
    if (_busy || _uploading) return;
    if (_attachments.length >= 5) {
      showToast(context, 'A message can include up to five attachments.');
      return;
    }
    final result = await FilePicker.pickFiles();
    if (result.isEmpty || !mounted) return;
    setState(() => _uploading = true);
    try {
      final url = await _media.uploadTicketAttachment(widget.ticket.id, result.single);
      if (mounted) setState(() => _attachments.add(url));
    } on ApiException catch (error) {
      if (mounted) showToast(context, error.message);
    } finally {
      if (mounted) setState(() => _uploading = false);
    }
  }

  Future<void> _sendReply() async {
    final text = _reply.text.trim();
    if (_busy || _uploading || (text.isEmpty && _attachments.isEmpty)) return;
    setState(() => _busy = true);
    try {
      await _media.sendTicketMessage(
        widget.ticket.id,
        text,
        List<String>.of(_attachments),
        replyToMessageId: _replyTo?.id,
      );
      if (!mounted) return;
      _reply.clear();
      setState(() {
        _attachments.clear();
        _replyTo = null;
      });
      await _load();
      if (mounted) setState(() => _busy = false);
    } on ApiException catch (error) {
      if (!mounted) return;
      setState(() => _busy = false);
      showToast(context, error.message);
    }
  }

  Future<void> _resolve() async {
    try {
      await api.resolveSupportTicket(widget.ticket.id);
      if (mounted) await _load();
    } on ApiException catch (error) {
      if (mounted) showToast(context, error.message);
    }
  }

  @override
  Widget build(BuildContext context) {
    final detail = _detail;
    final ticket = detail?.ticket ?? widget.ticket;
    final closed = ticket.status == 'RESOLVED' || ticket.status == 'CLOSED';
    return Scaffold(
      backgroundColor: Theme.of(context).scaffoldBackgroundColor,
      body: SafeArea(bottom: false, child: PageBody(maxWidth: 900, child: Column(children: [
        DetailHeader(title: ticket.ticketNumber, trailing: closed ? null : IconButton(tooltip: 'Mark resolved', onPressed: _resolve, icon: const Icon(Icons.check_circle_outline))),
        Expanded(child: detail == null ? const LoadingBlock() : ListView(padding: const EdgeInsets.fromLTRB(16, 4, 16, 20), children: [
          SurfaceCard(padding: const EdgeInsets.all(14), child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
            Text(ticket.subject, style: AtgText.h2), const SizedBox(height: 6),
            Text('${ticket.category} · ${ticket.status.replaceAll('_', ' ')}', style: AtgText.small),
            const SizedBox(height: 10), Text(ticket.description, style: AtgText.bodySmall),
          ])),
          const SizedBox(height: 14),
          for (final message in detail.messages)
            _messageBubble(
              message,
              canReply: !closed && !_busy && !_uploading,
            ),
        ])),
        if (!closed)
          SafeArea(top: false, child: Padding(padding: const EdgeInsets.fromLTRB(8, 8, 12, 12), child: Column(children: [
            if (_replyTo != null)
              QuotedMessageCard(
                author: _replyTo!.authorName,
                text: _replyTo!.text,
                hasAttachment: _replyTo!.attachmentUrls.isNotEmpty,
                onClear: () => setState(() => _replyTo = null),
              ),
            if (_attachments.isNotEmpty)
              Row(children: [
                Expanded(child: SupportAttachmentList(urls: List<String>.of(_attachments))),
                IconButton(tooltip: 'Remove attachments', onPressed: _busy || _uploading ? null : () => setState(_attachments.clear), icon: const Icon(Icons.close)),
              ]),
            Row(crossAxisAlignment: CrossAxisAlignment.end, children: [
              IconButton(tooltip: 'Attach a file', onPressed: _busy || _uploading ? null : _pickAttachment, icon: _uploading ? const SizedBox(width: 18, height: 18, child: CircularProgressIndicator(strokeWidth: 2)) : const Icon(Icons.attach_file_rounded)),
              Expanded(child: TextField(controller: _reply, focusNode: _replyFocus, minLines: 1, maxLines: 4, decoration: const InputDecoration(hintText: 'Reply to support…', border: OutlineInputBorder()), onSubmitted: (_) => _sendReply())),
              const SizedBox(width: 8),
              IconButton.filled(onPressed: _busy || _uploading ? null : _sendReply, icon: _busy ? const SizedBox(width: 18, height: 18, child: CircularProgressIndicator(strokeWidth: 2)) : const Icon(Icons.send_rounded)),
            ]),
          ]))),
      ]))),
    );
  }

  SupportMessage? _quotedMessage(int? messageId) {
    if (messageId == null) return null;
    for (final message in _detail?.messages ?? const <SupportMessage>[]) {
      if (message.id == messageId) return message;
    }
    return null;
  }

  Widget _messageBubble(SupportMessage message, {required bool canReply}) {
    final fromUser = message.authorType == 'USER';
    final quotedMessage = _quotedMessage(message.replyToMessageId);
    return Dismissible(
      key: ValueKey(message.id),
      direction: canReply ? DismissDirection.startToEnd : DismissDirection.none,
      confirmDismiss: (_) async {
        setState(() => _replyTo = message);
        _replyFocus.requestFocus();
        return false;
      },
      background: Container(
        alignment: Alignment.centerLeft,
        padding: const EdgeInsets.only(left: 20),
        decoration: BoxDecoration(
          color: AtgColors.primarySoft,
          borderRadius: BorderRadius.circular(14),
        ),
        child: const Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            Icon(Icons.reply_rounded, color: AtgColors.gold),
            SizedBox(width: 6),
            Text('Reply'),
          ],
        ),
      ),
      child: Align(
        alignment: fromUser ? Alignment.centerRight : Alignment.centerLeft,
        child: Container(
          constraints: const BoxConstraints(maxWidth: 620),
          margin: const EdgeInsets.only(bottom: 9),
          padding: const EdgeInsets.all(12),
          decoration: BoxDecoration(
            color: fromUser ? AtgColors.primarySoft : AtgColors.surface,
            border: Border.all(color: AtgColors.stroke),
            borderRadius: BorderRadius.circular(14),
          ),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              if (!fromUser)
                Padding(
                  padding: const EdgeInsets.only(bottom: 4),
                  child: Text(message.authorName, style: AtgText.tiny),
                ),
              if (quotedMessage != null)
                  QuotedMessageCard(
                    author: quotedMessage.authorName,
                    text: quotedMessage.text,
                    hasAttachment: quotedMessage.attachmentUrls.isNotEmpty,
                  ),
              if (message.text.isNotEmpty)
                Text(message.text, style: AtgText.bodySmall),
              SupportAttachmentList(urls: message.attachmentUrls),
            ],
          ),
        ),
      ),
    );
  }
}

class _SupportTicketForm extends StatefulWidget {
  const _SupportTicketForm();
  @override
  State<_SupportTicketForm> createState() => _SupportTicketFormState();
}

class _SupportTicketFormState extends State<_SupportTicketForm> {
  final _form = GlobalKey<FormState>();
  late final TextEditingController _name = TextEditingController(text: session.name);
  late final TextEditingController _phone = TextEditingController(text: session.phone);
  late final TextEditingController _email = TextEditingController(text: session.email);
  final _subject = TextEditingController();
  final _description = TextEditingController();
  String _category = 'GENERAL';
  String _preferred = 'IN_APP';
  bool _saving = false;

  @override
  void dispose() {
    _name.dispose();
    _phone.dispose();
    _email.dispose();
    _subject.dispose();
    _description.dispose();
    super.dispose();
  }

  Future<void> _submit() async {
    if (!_form.currentState!.validate() || _saving) return;
    setState(() => _saving = true);
    try {
      final conversation = await api.createSupportConversation();
      if (!mounted) return;
      final ticket = await api.createSupportTicket(conversationId: conversation.id, contactName: _name.text.trim(), phone: _phone.text.trim(), email: _email.text.trim(), preferredContact: _preferred, category: _category, subject: _subject.text.trim(), description: _description.text.trim());
      if (mounted) Navigator.of(context).pop(ticket);
    } on ApiException catch (error) {
      if (!mounted) return;
      setState(() => _saving = false);
      showMessage(context, 'Could not file the ticket', error.message);
    }
  }

  @override
  Widget build(BuildContext context) {
    return AlertDialog(
      title: const Text('File a support ticket'),
      content: SizedBox(width: 480, child: Form(key: _form, child: SingleChildScrollView(child: Column(mainAxisSize: MainAxisSize.min, children: [
        _field(_name, 'Your name'),
        _field(_phone, 'Phone number', keyboard: TextInputType.phone),
        _field(_email, 'Email (optional)', keyboard: TextInputType.emailAddress),
        _field(_subject, 'Subject'),
        DropdownButtonFormField<String>(initialValue: _category, decoration: const InputDecoration(labelText: 'Category'), items: const ['ACCOUNT', 'PAYMENTS', 'VIP', 'ACADEMY', 'SIGNALS', 'TECHNICAL', 'GENERAL'].map((value) => DropdownMenuItem(value: value, child: Text(value))).toList(), onChanged: (value) => setState(() => _category = value ?? 'GENERAL')),
        DropdownButtonFormField<String>(initialValue: _preferred, decoration: const InputDecoration(labelText: 'Preferred contact method'), items: const [DropdownMenuItem(value: 'IN_APP', child: Text('In app')), DropdownMenuItem(value: 'PHONE', child: Text('Phone')), DropdownMenuItem(value: 'WHATSAPP', child: Text('WhatsApp')), DropdownMenuItem(value: 'EMAIL', child: Text('Email'))], onChanged: (value) => setState(() => _preferred = value ?? 'IN_APP')),
        _field(_description, 'How can we help?', maxLines: 4),
      ])))),
      actions: [
        TextButton(onPressed: _saving ? null : () => Navigator.of(context).pop(), child: const Text('Cancel')),
        FilledButton(onPressed: _saving ? null : _submit, child: _saving ? const SizedBox(width: 18, height: 18, child: CircularProgressIndicator(strokeWidth: 2)) : const Text('Submit')),
      ],
    );
  }

  Widget _field(TextEditingController controller, String label, {TextInputType? keyboard, int maxLines = 1}) {
    return Padding(padding: const EdgeInsets.only(bottom: 10), child: TextFormField(controller: controller, keyboardType: keyboard, maxLines: maxLines, validator: (value) => value == null || value.trim().isEmpty ? 'Required' : null, decoration: InputDecoration(labelText: label)));
  }
}
