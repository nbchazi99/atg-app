import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:image_picker/image_picker.dart';

import '../api.dart';
import '../app_state.dart';
import '../format.dart';
import '../models.dart';
import '../theme.dart';
import '../widgets.dart';

/// Checkout for every paid service: creates a Dischub order, which pushes an
/// EcoCash payment prompt to the customer's phone. The customer approves the
/// prompt on their handset and this screen polls until the backend confirms
/// the payment — the customer never leaves the app (non-redirect integration,
/// see ecocash.md).
///
/// The screen never decides anything itself — `api.paymentStatus` hits our
/// backend, which re-verifies with the gateway before reporting success.
class PaymentCheckoutScreen extends StatefulWidget {
  const PaymentCheckoutScreen({
    super.key,
    required this.type,
    this.courseId,
    required this.serviceName,
    required this.amount,
    this.prefillPhone,
    this.depositAmount,
    this.depositDetails,
  });

  final String type;
  final int? courseId;
  final String serviceName;
  final double amount;
  final String? prefillPhone;
  final double? depositAmount;
  final Map<String, Object?>? depositDetails;

  @override
  State<PaymentCheckoutScreen> createState() => _PaymentCheckoutScreenState();
}

class _PaymentCheckoutScreenState extends State<PaymentCheckoutScreen> {
  final _phone = TextEditingController();

  String? _orderId;
  PaymentTx? _order;
  String _ecocashStatus = '';
  String? _error;
  bool _creating = false;
  bool _checking = false;
  bool _proofBusy = false;
  String? _proofError;
  XFile? _proofFile;
  String? _proofUrl;
  DepositResult? _depositRequest;
  Timer? _poll;
  final ImagePicker _imagePicker = ImagePicker();

  @override
  void initState() {
    super.initState();
    _phone.text = widget.prefillPhone ?? '';
  }

  @override
  void dispose() {
    _poll?.cancel();
    _phone.dispose();
    super.dispose();
  }

  bool get _settled =>
      _order != null &&
      (_order!.isPaid ||
          _order!.status == 'FAILED' ||
          _order!.status == 'EXPIRED');

  Future<void> _startPayment() async {
    final phone = _phone.text.trim();
    if (phone.isEmpty) {
      setState(() => _error = 'Enter the mobile number that will receive the payment prompt');
      return;
    }
    setState(() {
      _creating = true;
      _error = null;
    });
    try {
      final result = await api.createPaymentIntent(
        type: widget.type,
        courseId: widget.courseId,
        senderPhone: phone,
        depositDetails: widget.depositDetails,
      );
      if (!mounted) return;
      setState(() {
        _creating = false;
        _orderId = result.order.orderId;
        _order = result.order;
        _ecocashStatus = result.ecocashStatus;
      });
      _beginPolling();
    } on ApiException catch (e) {
      if (!mounted) return;
      setState(() {
        _creating = false;
        _error = e.message;
      });
    }
  }
  void _beginPolling() {
    _poll?.cancel();
    _poll = Timer.periodic(const Duration(seconds: 3), (_) => _check(quiet: true));
    _check(quiet: true);
  }

  Future<void> _check({bool quiet = false}) async {
    final orderId = _orderId;
    if (orderId == null || _checking) return;
    if (_settled) {
      _poll?.cancel();
      return;
    }
    setState(() => _checking = true);
    try {
      final order = await api.paymentStatus(orderId);
      if (!mounted) return;
      setState(() => _order = order);
      if (_settled) _poll?.cancel();
    } on ApiException catch (e) {
      if (!mounted) return;
      if (!quiet) setState(() => _error = e.message);
    } finally {
      if (mounted) setState(() => _checking = false);
    }
  }

  Future<void> _chooseProof() async {
    try {
      final file = await _imagePicker.pickImage(source: ImageSource.gallery);
      if (file == null || !mounted) return;
      setState(() {
        _proofFile = file;
        _proofUrl = null;
        _proofError = null;
      });
    } on PlatformException catch (error) {
      if (!mounted) return;
      setState(
        () => _proofError =
            error.message ?? 'Could not open the image gallery. Please try again.',
      );
    }
  }

  Future<void> _submitDepositProof() async {
    final order = _order;
    final file = _proofFile;
    if (order == null || file == null || _proofBusy) return;
    setState(() {
      _proofBusy = true;
      _proofError = null;
    });
    try {
      final proofUrl = _proofUrl ?? await api.uploadImage(file);
      final request = await api.submitDepositProof(
        orderId: order.orderId,
        proofUrl: proofUrl,
      );
      if (!mounted) return;
      setState(() {
        _proofUrl = proofUrl;
        _depositRequest = request;
        _proofBusy = false;
      });
    } on ApiException catch (error) {
      if (!mounted) return;
      setState(() {
        _proofBusy = false;
        _proofError = error.message;
      });
    }
  }

  void _restart() {
    _poll?.cancel();
    setState(() {
      _orderId = null;
      _order = null;
      _ecocashStatus = '';
      _error = null;
    });
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: AtgColors.bg,
      appBar: AppBar(
        title: const Text('Checkout', style: AtgText.h3),
        backgroundColor: AtgColors.bg,
        foregroundColor: AtgColors.ink,
        elevation: 0,
      ),
      body: SafeArea(
        child: Center(
          child: ConstrainedBox(
            constraints: const BoxConstraints(maxWidth: 560),
            child: Padding(
              padding: const EdgeInsets.fromLTRB(20, 8, 20, 24),
              child: _buildBody(),
            ),
          ),
        ),
      ),
    );
  }

  Widget _buildBody() {
    if (_order != null && _order!.isPaid) {
      if (widget.type == 'DEPOSIT') {
        final request = _depositRequest;
        if (request != null) {
          return _DepositSubmittedView(
            request: request,
            onDone: () => Navigator.of(context).pop(true),
          );
        }
        return _DepositProofView(
          order: _order!,
          depositAmount:
              widget.depositAmount ?? _order!.depositAmount ?? _order!.amount,
          fileName: _proofFile?.name,
          busy: _proofBusy,
          error: _proofError,
          onChoose: _chooseProof,
          onSubmit: _proofFile == null ? null : _submitDepositProof,
        );
      }
      return _SuccessView(order: _order!);
    }
    if (_order != null && (_order!.status == 'FAILED' || _order!.status == 'EXPIRED')) {
      return _FailedView(order: _order!, onRetry: _restart);
    }
    if (_orderId != null) {
      return _WaitingView(
        order: _order,
        ecocashStatus: _ecocashStatus,
        phone: _phone.text.trim(),
        checking: _checking,
        onCheckNow: () => _check(),
      );
    }
    return _FormView(
      serviceName: widget.serviceName,
      amount: widget.amount,
      phone: _phone,
      isDeposit: widget.type == 'DEPOSIT',
      creating: _creating,
      error: _error,
      onPay: _startPayment,
    );
  }
}

class _FormView extends StatelessWidget {
  const _FormView({
    required this.serviceName,
    required this.amount,
    required this.phone,
    required this.isDeposit,
    required this.creating,
    required this.error,
    required this.onPay,
  });

  final String serviceName;
  final double amount;
  final TextEditingController phone;
  final bool isDeposit;
  final bool creating;
  final String? error;
  final VoidCallback onPay;

  @override
  Widget build(BuildContext context) {
    return ListView(
      shrinkWrap: true,
      children: [
        SurfaceCard(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(serviceName, style: AtgText.h3),
              const SizedBox(height: 6),
              Text('Total due', style: AtgText.small.copyWith(color: AtgColors.muted)),
              const SizedBox(height: 4),
              Text(money(amount), style: AtgText.h1),
              const SizedBox(height: 16),
              const Divider(height: 1),
              const SizedBox(height: 16),
              Text(
                isDeposit
                    ? 'Press send and an EcoCash payment prompt will arrive on '
                        'the number below. Enter your PIN on your phone. After '
                        'payment is confirmed, upload a screenshot of the '
                        'receipt; an administrator must approve the deposit.'
                    : 'Press send and an EcoCash payment prompt will arrive on '
                        'the number below. Approve it on your phone — you stay '
                        'in this app, and the purchase unlocks automatically '
                        'once the payment is confirmed.',
                style: AtgText.bodySmall.copyWith(color: AtgColors.inkSoft),
              ),
            ],
          ),
        ),
        const SizedBox(height: 16),
        AtgField(
          label: 'EcoCash number for the payment prompt',
          controller: phone,
          hint: '0770000000',
          keyboardType: TextInputType.phone,
        ),
        if (error != null) ...[
          const SizedBox(height: 12),
          Container(
            padding: const EdgeInsets.all(12),
            decoration: BoxDecoration(
              color: AtgColors.redBg,
              borderRadius: BorderRadius.circular(12),
            ),
            child: Text(error!, style: AtgText.small.copyWith(color: AtgColors.redText)),
          ),
        ],
        const SizedBox(height: 20),
        PrimaryButton(
          label: 'Send prompt · Pay ${money(amount)}',
          onPressed: onPay,
          loading: creating,
          icon: Icons.phone_iphone,
        ),
        const SizedBox(height: 10),
        Center(
          child: Text(
            'Payments are processed by Dischub',
            style: AtgText.tiny.copyWith(color: AtgColors.muted),
          ),
        ),
      ],
    );
  }
}

class _DepositProofView extends StatelessWidget {
  const _DepositProofView({
    required this.order,
    required this.depositAmount,
    required this.fileName,
    required this.busy,
    required this.error,
    required this.onChoose,
    required this.onSubmit,
  });

  final PaymentTx order;
  final double depositAmount;
  final String? fileName;
  final bool busy;
  final String? error;
  final VoidCallback onChoose;
  final VoidCallback? onSubmit;

  @override
  Widget build(BuildContext context) {
    return ListView(
      shrinkWrap: true,
      children: [
        SurfaceCard(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Row(
                children: [
                  const Icon(Icons.check_circle, color: AtgColors.greenText),
                  const SizedBox(width: 10),
                  Expanded(
                    child: Text('EcoCash payment confirmed', style: AtgText.h3),
                  ),
                ],
              ),
              const SizedBox(height: 10),
              Text(
                'Upload a screenshot of the successful EcoCash receipt to submit your deposit for admin review. '
                'Do not include or share your EcoCash PIN.',
                style: AtgText.bodySmall.copyWith(color: AtgColors.inkSoft),
              ),
              const SizedBox(height: 16),
              _proofRow('Weltrade deposit', money(depositAmount)),
              _proofRow('Total paid', money(order.paidAmount ?? order.amount)),
              _proofRow('EcoCash reference', order.orderId),
            ],
          ),
        ),
        const SizedBox(height: 18),
        OutlinedButton.icon(
          onPressed: busy ? null : onChoose,
          icon: const Icon(Icons.image_outlined),
          label: Text(fileName ?? 'Choose payment screenshot'),
        ),
        if (error != null) ...[
          const SizedBox(height: 12),
          Container(
            padding: const EdgeInsets.all(12),
            decoration: BoxDecoration(
              color: AtgColors.redBg,
              borderRadius: BorderRadius.circular(12),
            ),
            child: Text(
              error!,
              style: AtgText.small.copyWith(color: AtgColors.redText),
            ),
          ),
        ],
        const SizedBox(height: 18),
        PrimaryButton(
          label: busy ? 'Uploading and submitting…' : 'Upload screenshot & submit',
          onPressed: onSubmit,
          loading: busy,
          icon: Icons.upload_rounded,
        ),
      ],
    );
  }
}

class _DepositSubmittedView extends StatelessWidget {
  const _DepositSubmittedView({
    required this.request,
    required this.onDone,
  });

  final DepositResult request;
  final VoidCallback onDone;

  @override
  Widget build(BuildContext context) {
    return Center(
      child: ListView(
        shrinkWrap: true,
        children: [
          const Icon(
            Icons.hourglass_top_rounded,
            size: 64,
            color: AtgColors.gold,
          ),
          const SizedBox(height: 18),
          Text(
            'Awaiting admin approval',
            style: AtgText.h2,
            textAlign: TextAlign.center,
          ),
          const SizedBox(height: 8),
          Text(
            'Your EcoCash payment is confirmed and the screenshot was submitted. '
            'The deposit will remain pending until an administrator reviews it.',
            textAlign: TextAlign.center,
            style: AtgText.body.copyWith(color: AtgColors.inkSoft),
          ),
          const SizedBox(height: 18),
          SurfaceCard(
            child: Column(
              children: [
                _proofRow('Deposit', money(request.amount)),
                _proofRow('Admin fee', money(request.fee)),
                _proofRow('Total paid', money(request.totalPaid)),
                _proofRow('Request', 'DEP-${request.id}'),
                _proofRow('EcoCash reference', request.paymentOrderId ?? '—'),
              ],
            ),
          ),
          const SizedBox(height: 22),
          SizedBox(
            width: 260,
            child: PrimaryButton(label: 'Done', onPressed: onDone),
          ),
        ],
      ),
    );
  }
}

Widget _proofRow(String label, String value) {
  return Padding(
    padding: const EdgeInsets.symmetric(vertical: 6),
    child: Row(
      mainAxisAlignment: MainAxisAlignment.spaceBetween,
      children: [
        Text(label, style: AtgText.small.copyWith(color: AtgColors.muted)),
        Flexible(
          child: Text(
            value,
            textAlign: TextAlign.end,
            style: AtgText.small.copyWith(fontWeight: FontWeight.w700),
          ),
        ),
      ],
    ),
  );
}

class _WaitingView extends StatelessWidget {
  const _WaitingView({
    required this.order,
    required this.ecocashStatus,
    required this.phone,
    required this.checking,
    required this.onCheckNow,
  });

  final PaymentTx? order;
  final String ecocashStatus;
  final String phone;
  final bool checking;
  final VoidCallback onCheckNow;

  @override
  Widget build(BuildContext context) {
    return Center(
      child: Column(
        mainAxisAlignment: MainAxisAlignment.center,
        children: [
          const SizedBox(
            width: 46,
            height: 46,
            child: CircularProgressIndicator(strokeWidth: 3, color: AtgColors.primary),
          ),
          const SizedBox(height: 22),
          Text('Approve the prompt on your phone', style: AtgText.h3),
          const SizedBox(height: 8),
          Text(
            phone.isEmpty
                ? 'An EcoCash payment prompt has been sent. Check your phone, '
                      'enter your EcoCash PIN to authorise the payment, and this '
                      'screen will update automatically.'
                : 'An EcoCash payment prompt was sent to $phone. Check that '
                      'phone, enter your EcoCash PIN to authorise the payment, '
                      'and this screen will update automatically.',
            textAlign: TextAlign.center,
            style: AtgText.bodySmall.copyWith(color: AtgColors.inkSoft),
          ),
          if (ecocashStatus.isNotEmpty) ...[
            const SizedBox(height: 14),
            AtgPill(
              text: ecocashStatus.toUpperCase(),
              background: AtgColors.primarySoft,
              foreground: AtgColors.gold,
              fontSize: 10,
            ),
          ],
          if (order != null) ...[
            const SizedBox(height: 14),
            Text(
              'Reference ${order!.orderId} · ${money(order!.amount)}',
              style: AtgText.small.copyWith(color: AtgColors.muted),
            ),
          ],
          const SizedBox(height: 26),
          SizedBox(
            width: 280,
            child: PrimaryButton(
              label: "I've approved it — check now",
              onPressed: onCheckNow,
              loading: checking,
            ),
          ),
        ],
      ),
    );
  }
}

class _SuccessView extends StatelessWidget {
  const _SuccessView({required this.order});

  final PaymentTx order;

  @override
  Widget build(BuildContext context) {
    return Center(
      child: Column(
        mainAxisAlignment: MainAxisAlignment.center,
        children: [
          Container(
            width: 76,
            height: 76,
            decoration: BoxDecoration(
              color: AtgColors.greenBg,
              shape: BoxShape.circle,
            ),
            child: Icon(Icons.check, size: 42, color: AtgColors.greenText),
          ),
          const SizedBox(height: 22),
          Text('Payment confirmed', style: AtgText.h2),
          const SizedBox(height: 8),
          Text(
            '${order.serviceName} is now unlocked.',
            textAlign: TextAlign.center,
            style: AtgText.body.copyWith(color: AtgColors.inkSoft),
          ),
          const SizedBox(height: 18),
          SurfaceCard(
            child: Column(
              children: [
                _row('Amount', money(order.amount)),
                _row('Reference', order.orderId),
                _row('Receipt', order.receiptNo ?? '—'),
                if (order.paidAt != null) _row('Paid', timeAgo(order.paidAt)),
              ],
            ),
          ),
          const SizedBox(height: 24),
          SizedBox(
            width: 260,
            child: PrimaryButton(
              label: 'Done',
              onPressed: () => Navigator.of(context).pop(true),
            ),
          ),
        ],
      ),
    );
  }

  Widget _row(String label, String value) {
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 7),
      child: Row(
        mainAxisAlignment: MainAxisAlignment.spaceBetween,
        children: [
          Text(label, style: AtgText.small.copyWith(color: AtgColors.muted)),
          Text(value, style: AtgText.small.copyWith(fontWeight: FontWeight.w700)),
        ],
      ),
    );
  }
}

class _FailedView extends StatelessWidget {
  const _FailedView({required this.order, required this.onRetry});

  final PaymentTx order;
  final VoidCallback onRetry;

  @override
  Widget build(BuildContext context) {
    final reason = order.statusReason;
    return Center(
      child: Column(
        mainAxisAlignment: MainAxisAlignment.center,
        children: [
          Container(
            width: 76,
            height: 76,
            decoration: BoxDecoration(
              color: AtgColors.redBg,
              shape: BoxShape.circle,
            ),
            child: Icon(Icons.close, size: 42, color: AtgColors.redText),
          ),
          const SizedBox(height: 22),
          Text(
            order.status == 'EXPIRED' ? 'Payment expired' : 'Payment failed',
            style: AtgText.h2,
          ),
          const SizedBox(height: 8),
          Text(
            reason == null || reason.isEmpty
                ? 'The payment was not completed. You can try again.'
                : reason,
            textAlign: TextAlign.center,
            style: AtgText.body.copyWith(color: AtgColors.inkSoft),
          ),
          const SizedBox(height: 8),
          Text(
            'Reference ${order.orderId}',
            style: AtgText.small.copyWith(color: AtgColors.muted),
          ),
          const SizedBox(height: 26),
          SizedBox(
            width: 260,
            child: PrimaryButton(label: 'Try again', onPressed: onRetry),
          ),
        ],
      ),
    );
  }
}
