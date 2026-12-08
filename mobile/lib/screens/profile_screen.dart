import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:image_picker/image_picker.dart';

import '../api.dart';
import '../apple_iap.dart';
import '../app_state.dart';
import '../format.dart';
import '../models.dart';
import '../realtime.dart';
import '../responsive.dart';
import '../theme.dart';
import '../widgets.dart';
import 'admin_screen.dart';
import 'payment_checkout_screen.dart';
import 'payment_history_screen.dart';
import 'settings_screen.dart';
import 'support_screen.dart';

class ProfileScreen extends StatefulWidget {
  const ProfileScreen({super.key});

  @override
  State<ProfileScreen> createState() => _ProfileScreenState();
}

class _ProfileScreenState extends State<ProfileScreen> {
  List<Purchase> _purchases = const [];
  List<WalletTx> _transactions = const [];
  Settings? _settings;
  bool _loading = true;
  bool _ordering = false;
  String? _pendingType;
  String? _derivStorePrice;
  String? _weltradeStorePrice;
  VoidCallback? _unbind;

  @override
  void initState() {
    super.initState();
    _load();
    _unbind = realtime.bind({
      AtgScope.myHome(session.id),
      AtgScope.wallet(session.id),
      AtgScope.rooms,
      AtgScope.courses,
      AtgScope.settings,
    }, _load);
  }

  @override
  void dispose() {
    _unbind?.call();
    super.dispose();
  }

  Future<void> _load() async {
    try {
      final results = await Future.wait([
        api.me(),
        api.purchases(),
        api.wallet(),
        api.settings(),
      ]);
      if (!mounted) return;
      await session.saveUser(results[0] as AppUser);
      if (!mounted) return;
      setState(() {
        _purchases = results[1] as List<Purchase>;
        _transactions = (results[2] as WalletData).transactions;
        _settings = results[3] as Settings;
        _loading = false;
      });
      if (defaultTargetPlatform == TargetPlatform.iOS) {
        try {
          final storeProducts = await AppleIap.instance.products({
            AppleIap.derivVipProductId,
            AppleIap.weltradeVipProductId,
          });
          if (!mounted) return;
          setState(() {
            _derivStorePrice =
                storeProducts[AppleIap.derivVipProductId]?.price;
            _weltradeStorePrice =
                storeProducts[AppleIap.weltradeVipProductId]?.price;
          });
        } on ApiException catch (e) {
          if (mounted) showToast(context, e.message);
        }
      }
    } on ApiException catch (e) {
      if (!mounted) return;
      setState(() => _loading = false);
      showToast(context, e.message);
    } catch (_) {
      if (!mounted) return;
      setState(() => _loading = false);
      showToast(context, 'Could not load your profile. Pull down to retry.');
    }
  }

  Future<void> _changeAvatar() async {
    XFile? image;
    try {
      image = await ImagePicker().pickImage(
        source: ImageSource.gallery,
        imageQuality: 85,
      );
    } catch (_) {
      if (mounted) {
        showMessage(
          context,
          'Could not open the gallery',
          'Allow photo access for ATG and try again.',
        );
      }
      return;
    }
    if (image == null || !mounted) return;
    try {
      final url = await api.uploadImage(image);
      final user = await api.updateProfile(avatarUrl: url);
      await session.saveUser(user);
      if (mounted) await _load();
    } on ApiException catch (e) {
      if (mounted) showToast(context, e.message);
    } catch (_) {
      if (mounted) showToast(context, 'Could not update profile picture');
    }
  }

  Future<void> _join(String type) async {
    if (_ordering) return;
    final isIos = defaultTargetPlatform == TargetPlatform.iOS;
    final settings = _settings;
    if (!isIos && settings == null) {
      showToast(context, 'Membership prices are still loading');
      return;
    }
    final amount = settings == null
        ? 0.0
        : type == 'VIP_DERIV'
        ? settings.derivVipPrice
        : settings.weltradeVipPrice;
    if (!isIos && amount <= 0) {
      showToast(context, 'This membership is not currently for sale');
      return;
    }
    final label = type == 'VIP_DERIV' ? 'Deriv VIP' : 'Weltrade VIP';
    setState(() {
      _ordering = true;
      _pendingType = type;
    });
    try {
      final paid = isIos
          ? await AppleIap.instance.purchase(
              type == 'VIP_DERIV'
                  ? AppleIap.derivVipProductId
                  : AppleIap.weltradeVipProductId,
              api,
            )
          : await Navigator.of(context).push<bool>(
              MaterialPageRoute(
                builder: (_) => PaymentCheckoutScreen(
                  type: type,
                  serviceName: '$label membership',
                  amount: amount,
                  prefillPhone: session.phone,
                ),
              ),
            );
      if (!mounted) return;
      if (paid == true) {
        showToast(context, '$label unlocked');
        await _load();
      }
    } on ApiException catch (e) {
      if (mounted) showMessage(context, 'Could not complete the purchase', e.message);
    } finally {
      if (mounted) {
        setState(() {
          _ordering = false;
          _pendingType = null;
        });
      }
    }
  }

  Future<void> _logout() async {
    final confirmed = await confirmAction(
      context,
      title: 'Sign out?',
      message:
          'Your session on this phone ends. Courses, purchases and requests stay on your account.',
      confirmLabel: 'Sign out',
      cancelLabel: 'Stay',
      destructive: true,
    );
    if (!confirmed) return;
    await session.logout();
    if (!mounted) return;
    Navigator.of(context).popUntil((route) => route.isFirst);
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
              const DetailHeader(title: 'Profile'),
              Expanded(
                child: RefreshIndicator(
                  color: AtgColors.primary,
                  onRefresh: _load,
                  child: ListView(
                    physics: const AlwaysScrollableScrollPhysics(),
                    padding: const EdgeInsets.fromLTRB(16, 4, 16, 28),
                    children: [
                      _identityCard(),
                      const SizedBox(height: 14),
                      SurfaceCard(
                        padding: const EdgeInsets.all(14),
                        onTap: () => Navigator.of(context).push(
                          MaterialPageRoute(
                            builder: (_) => const SettingsScreen(),
                          ),
                        ),
                        child: const _NavigationRow(
                          icon: Icons.settings_outlined,
                          title: 'Settings',
                          subtitle: 'Appearance and app preferences.',
                        ),
                      ),
                      const SizedBox(height: 10),
                      SurfaceCard(
                        padding: const EdgeInsets.all(14),
                        onTap: () => Navigator.of(context).push(
                          MaterialPageRoute(
                            builder: (_) => const PaymentHistoryScreen(),
                          ),
                        ),
                        child: const _NavigationRow(
                          icon: Icons.receipt_long_outlined,
                          title: 'Payment history',
                          subtitle: 'View gateway payment status and receipts.',
                        ),
                      ),
                      const SizedBox(height: 10),
                      SurfaceCard(
                        padding: const EdgeInsets.all(14),
                        onTap: () => Navigator.of(context).push(
                          MaterialPageRoute(
                            builder: (_) => const SupportScreen(),
                          ),
                        ),
                        child: const _NavigationRow(
                          icon: Icons.support_agent_rounded,
                          title: 'Help & Support',
                          subtitle: 'File a request and follow replies from the ATG support team.',
                        ),
                      ),
                      const SizedBox(height: 14),
                      _membershipCard(),
                      if (session.isAdmin) ...[
                        const SizedBox(height: 14),
                        SurfaceCard(
                          padding: const EdgeInsets.all(14),
                          onTap: () => Navigator.of(context).push(
                            MaterialPageRoute(
                              builder: (_) => const AdminScreen(),
                            ),
                          ),
                          child: const _NavigationRow(
                            icon: Icons.shield_outlined,
                            title: 'Admin dashboard',
                            subtitle:
                                'Review requests, users, signals, courses and settings.',
                          ),
                        ),
                      ],
                      const Padding(
                        padding: EdgeInsets.fromLTRB(2, 22, 2, 8),
                        child: SectionLabel('PURCHASES'),
                      ),
                      if (_loading && _purchases.isEmpty)
                        const LoadingBlock(padding: 16)
                      else if (_purchases.isEmpty)
                        const SurfaceCard(
                          padding: EdgeInsets.all(14),
                          child: Text('No purchases yet.', style: AtgText.small),
                        )
                      else
                        SurfaceCard(
                          padding: const EdgeInsets.symmetric(
                            horizontal: 14,
                            vertical: 4,
                          ),
                          child: Column(
                            children: [
                              for (var i = 0; i < _purchases.length; i++)
                                _PurchaseRow(
                                  purchase: _purchases[i],
                                  showDivider: i != _purchases.length - 1,
                                ),
                            ],
                          ),
                        ),
                      const Padding(
                        padding: EdgeInsets.fromLTRB(2, 22, 2, 8),
                        child: SectionLabel('RECENT ACTIVITY'),
                      ),
                      if (_transactions.isEmpty)
                        const SurfaceCard(
                          padding: EdgeInsets.all(14),
                          child: Text(
                            'Deposits and withdrawals show up here.',
                            style: AtgText.small,
                          ),
                        )
                      else
                        SurfaceCard(
                          padding: const EdgeInsets.symmetric(
                            horizontal: 14,
                            vertical: 2,
                          ),
                          child: Column(
                            children: [
                              for (var i = 0; i < _transactions.length; i++)
                                TxRow(
                                  tx: _transactions[i],
                                  showDivider: i != _transactions.length - 1,
                                ),
                            ],
                          ),
                        ),
                      const SizedBox(height: 22),
                      OutlineButton(
                        label: 'Sign out',
                        icon: Icons.logout_rounded,
                        foreground: AtgColors.redText,
                        onPressed: _logout,
                      ),
                      const SizedBox(height: 14),
                      Text(
                        'Education and signals only. No financial advice.',
                        textAlign: TextAlign.center,
                        style: TextStyle(fontSize: 10.5, color: AtgColors.muted),
                      ),
                    ],
                  ),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }

  Widget _identityCard() {
    return SurfaceCard(
      child: Row(
        children: [
          AvatarCircle(
            text: session.initialsText,
            size: 60,
            imageUrl: session.avatarUrl,
            onTap: _changeAvatar,
          ),
          const SizedBox(width: 14),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(session.name, style: AtgText.h1),
                const SizedBox(height: 2),
                Text(session.email, style: AtgText.small),
                if (session.phone.isNotEmpty)
                  Text(session.phone, style: AtgText.small),
                const SizedBox(height: 8),
                Wrap(
                  spacing: 6,
                  runSpacing: 6,
                  children: [
                    AtgPill(
                      text: session.isAdmin ? 'ADMIN' : 'LEARNER',
                      background: session.isAdmin
                          ? AtgColors.primarySoft
                          : AtgColors.greyChip,
                      foreground: session.isAdmin
                          ? AtgColors.gold
                          : AtgColors.muted,
                    ),
                    AtgPill(
                      text: session.membershipText.toUpperCase(),
                      background: session.membership == 'NONE'
                          ? AtgColors.greyChip
                          : AtgColors.greenBg,
                      foreground: session.membership == 'NONE'
                          ? AtgColors.muted
                          : AtgColors.greenText,
                    ),
                    AtgPill(
                      text: '${session.points} POINTS',
                      background: AtgColors.primarySoft,
                      foreground: AtgColors.gold,
                      icon: Icons.star_rounded,
                    ),
                  ],
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }

  Widget _membershipCard() {
    final membership = session.membership;
    final hasDeriv = hasVipMembership(membership, 'DERIV_VIP');
    final hasWeltrade = hasVipMembership(membership, 'WELTRADE_VIP');
    final settings = _settings;
    final derivPrice = settings?.derivVipPrice ?? 0;
    final weltradePrice = settings?.weltradeVipPrice ?? 0;
    return SurfaceCard(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              const Expanded(child: SectionLabel('VIP MEMBERSHIP')),
              AtgPill(
                text: session.membershipText.toUpperCase(),
                background: membership == 'NONE'
                    ? AtgColors.greyChip
                    : AtgColors.greenBg,
                foreground: membership == 'NONE'
                    ? AtgColors.muted
                    : AtgColors.greenText,
              ),
            ],
          ),
          const SizedBox(height: 8),
          Text(
            defaultTargetPlatform == TargetPlatform.iOS
                ? 'VIP access lasts 30 days. Prices are set by Apple and shown in your local currency.'
                : 'VIP rooms unlock automatically after payment is confirmed. Prices are managed by the ATG administrator.',
            style: AtgText.bodySmall,
          ),
          const SizedBox(height: 14),
          Row(
            children: [
              Expanded(
                child: _MembershipOption(
                  title: 'Deriv VIP',
                  price: defaultTargetPlatform == TargetPlatform.iOS
                      ? (_derivStorePrice ?? 'App Store')
                      : derivPrice > 0
                      ? money(derivPrice)
                      : 'Price unavailable',
                  active: hasDeriv,
                  busy: _pendingType == 'VIP_DERIV',
                  busyLabel: defaultTargetPlatform == TargetPlatform.iOS
                      ? 'Purchasing…'
                      : 'Uploading…',
                  actionLabel: defaultTargetPlatform == TargetPlatform.iOS
                      ? 'Buy for 30 days'
                      : 'Pay proof and join',
                  onTap: hasDeriv ||
                          (defaultTargetPlatform != TargetPlatform.iOS &&
                              (settings == null || derivPrice <= 0))
                      ? null
                      : () => _join('VIP_DERIV'),
                ),
              ),
              const SizedBox(width: 10),
              Expanded(
                child: _MembershipOption(
                  title: 'Weltrade VIP',
                  price: defaultTargetPlatform == TargetPlatform.iOS
                      ? (_weltradeStorePrice ?? 'App Store')
                      : weltradePrice > 0
                      ? money(weltradePrice)
                      : 'Price unavailable',
                  active: hasWeltrade,
                  busy: _pendingType == 'VIP_WELTRADE',
                  busyLabel: defaultTargetPlatform == TargetPlatform.iOS
                      ? 'Purchasing…'
                      : 'Uploading…',
                  actionLabel: defaultTargetPlatform == TargetPlatform.iOS
                      ? 'Buy for 30 days'
                      : 'Pay proof and join',
                  onTap: hasWeltrade ||
                          (defaultTargetPlatform != TargetPlatform.iOS &&
                              (settings == null || weltradePrice <= 0))
                      ? null
                      : () => _join('VIP_WELTRADE'),
                ),
              ),
            ],
          ),
          if (_ordering) ...[
            const SizedBox(height: 12),
            Row(
              children: [
                SizedBox(
                  width: 16,
                  height: 16,
                  child: CircularProgressIndicator(
                    strokeWidth: 2,
                    color: AtgColors.gold,
                  ),
                ),
                const SizedBox(width: 8),
                const Text('Opening secure checkout…', style: AtgText.small),
              ],
            ),
          ],
        ],
      ),
    );
  }
}

class _NavigationRow extends StatelessWidget {
  const _NavigationRow({
    required this.icon,
    required this.title,
    required this.subtitle,
  });

  final IconData icon;
  final String title;
  final String subtitle;

  @override
  Widget build(BuildContext context) {
    return Row(
      children: [
        Icon(icon, color: AtgColors.gold, size: 20),
        const SizedBox(width: 10),
        Expanded(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(title, style: AtgText.h3),
              const SizedBox(height: 2),
              Text(subtitle, style: AtgText.small),
            ],
          ),
        ),
        Icon(Icons.chevron_right_rounded, color: AtgColors.muted),
      ],
    );
  }
}

class _MembershipOption extends StatelessWidget {
  const _MembershipOption({
    required this.title,
    required this.price,
    required this.active,
    required this.busy,
    required this.busyLabel,
    required this.actionLabel,
    required this.onTap,
  });

  final String title;
  final String price;
  final bool active;
  final bool busy;
  final String busyLabel;
  final String actionLabel;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) {
    return InkWell(
      onTap: busy ? null : onTap,
      borderRadius: BorderRadius.circular(14),
      child: Container(
        padding: const EdgeInsets.all(12),
        decoration: BoxDecoration(
          color: active ? AtgColors.surfaceAlt : AtgColors.surface,
          borderRadius: BorderRadius.circular(14),
          border: Border.all(
            color: active ? AtgColors.greenText : AtgColors.stroke,
          ),
        ),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(title, style: AtgText.h3),
            const SizedBox(height: 2),
            Text(price, style: AtgText.small),
            const SizedBox(height: 8),
            Text(
              busy
                  ? busyLabel
                  : (active ? 'Active membership' : actionLabel),
              style: TextStyle(
                fontSize: 11,
                fontWeight: FontWeight.w700,
                color: active ? AtgColors.greenText : AtgColors.gold,
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _PurchaseRow extends StatelessWidget {
  const _PurchaseRow({required this.purchase, required this.showDivider});

  final Purchase purchase;
  final bool showDivider;

  static String _label(String type) {
    switch (type) {
      case 'COURSE':
        return 'Course';
      case 'VIP_DERIV':
        return 'Deriv VIP';
      case 'VIP_WELTRADE':
        return 'Weltrade VIP';
      default:
        return type;
    }
  }

  @override
  Widget build(BuildContext context) {
    return Column(
      children: [
        Padding(
          padding: const EdgeInsets.symmetric(vertical: 11),
          child: Row(
            children: [
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(_label(purchase.type), style: AtgText.h3),
                    const SizedBox(height: 2),
                    Text(timeAgo(purchase.createdAt), style: AtgText.small),
                  ],
                ),
              ),
              Text(
                money(purchase.amount, currency: purchase.currency),
                style: TextStyle(
                  fontSize: 14,
                  fontWeight: FontWeight.w800,
                  color: AtgColors.ink,
                ),
              ),
              const SizedBox(width: 8),
              StatusPill(purchase.status),
            ],
          ),
        ),
        if (showDivider) const Divider(height: 1),
      ],
    );
  }
}
