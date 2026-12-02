import 'package:flutter/material.dart';

import '../api.dart';
import '../app_state.dart';
import '../models.dart';
import '../realtime.dart';
import '../responsive.dart';
import '../theme.dart';
import '../widgets.dart';
import 'profile_screen.dart';
import 'signal_detail_screen.dart';

class SignalsScreen extends StatefulWidget {
  const SignalsScreen({super.key});

  @override
  State<SignalsScreen> createState() => _SignalsScreenState();
}

class _SignalsScreenState extends State<SignalsScreen> {
  static const _filters = [
    (label: 'Open', status: 'LIVE', audience: 'OPEN FLOOR'),
    (label: 'Weltrade VIP', status: 'LIVE', audience: 'WELTRADE VIP'),
    (label: 'Deriv VIP', status: 'LIVE', audience: 'DERIV VIP'),
    (label: 'Closed', status: 'CLOSED', audience: null),
  ];

  int _filter = 0;
  List<Signal> _items = const [];
  String _subtitle = 'Loading the floor…';
  bool _loading = true;
  int _request = 0;
  VoidCallback? _unbind;

  @override
  void initState() {
    super.initState();
    _load();
    _unbind = realtime.bind({
      AtgScope.signals,
      AtgScope.home,
      AtgScope.settings,
    }, _load);
  }

  @override
  void dispose() {
    _unbind?.call();
    super.dispose();
  }

  Future<void> _load() async {
    final request = ++_request;
    setState(() => _loading = true);
    try {
      final filter = _filters[_filter];
      final signals = await api.signals(status: filter.status);
      if (!mounted || request != _request) return;
      final audience = filter.audience;
      final items = audience == null
          ? signals
          : signals
                .where(
                  (signal) =>
                      signal.roomLabel.trim().toUpperCase() == audience,
                )
                .toList();
      setState(() {
        _items = items;
        _loading = false;
        _subtitle = items.length == 1 ? '1 signal' : '${items.length} signals';
      });
    } on ApiException catch (e) {
      if (!mounted || request != _request) return;
      setState(() => _loading = false);
      showToast(context, e.message);
    }
  }

  void _openProfile() {
    Navigator.of(context)
        .push(MaterialPageRoute(builder: (_) => const ProfileScreen()));
  }

  @override
  Widget build(BuildContext context) {
    return SafeArea(
      bottom: false,
      child: PageBody(
        maxWidth: 1080,
        child: Column(
          children: [
            TabHeader(
              title: 'Signals',
              subtitle: _subtitle,
              onBell: () => notifyAllCaughtUp(context),
              onAvatar: _openProfile,
            ),
            SizedBox(
              height: 54,
              child: ListView.separated(
                scrollDirection: Axis.horizontal,
                padding: const EdgeInsets.fromLTRB(16, 6, 16, 4),
                itemCount: _filters.length,
                separatorBuilder: (_, _) => const SizedBox(width: 8),
                itemBuilder: (context, index) => SizedBox(
                  width: index == 0 || index == 3 ? 82 : 116,
                  child: AtgChip(
                    label: _filters[index].label,
                    selected: _filter == index,
                    onTap: () {
                      if (index == _filter) return;
                      setState(() => _filter = index);
                      _load();
                    },
                  ),
                ),
              ),
            ),
            Expanded(
              child: RefreshIndicator(
                color: AtgColors.primary,
                backgroundColor: Theme.of(context).colorScheme.surface,
                onRefresh: _load,
                child: _loading && _items.isEmpty
                    ? ListView(
                        physics: const AlwaysScrollableScrollPhysics(),
                        children: const [LoadingBlock()],
                      )
                    : _items.isEmpty
                    ? ListView(
                        physics: const AlwaysScrollableScrollPhysics(),
                        padding: const EdgeInsets.only(top: 30),
                        children: const [
                          EmptyState(
                            title: 'Nothing here yet',
                            message: 'Signals appear here as soon as the floor posts them.',
                            icon: Icons.bolt_outlined,
                          ),
                        ],
                      )
                    : _SignalGrid(
                        items: _items,
                        onOpen: (signal) => Navigator.of(context).push(
                          MaterialPageRoute(
                            builder: (_) => SignalDetailScreen(signal: signal),
                          ),
                        ),
                      ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _SignalGrid extends StatelessWidget {
  const _SignalGrid({required this.items, required this.onOpen});

  final List<Signal> items;
  final ValueChanged<Signal> onOpen;

  @override
  Widget build(BuildContext context) {
    final twoUp = AtgLayout.of(context).columns > 1;
    if (!twoUp) {
      return ListView.builder(
        physics: const AlwaysScrollableScrollPhysics(),
        padding: const EdgeInsets.fromLTRB(16, 10, 16, 100),
        itemCount: items.length,
        itemBuilder: (context, index) =>
            SignalCard(signal: items[index], onTap: () => onOpen(items[index])),
      );
    }
    return ListView.builder(
      physics: const AlwaysScrollableScrollPhysics(),
      padding: const EdgeInsets.fromLTRB(16, 10, 16, 100),
      itemCount: (items.length / 2).ceil(),
      itemBuilder: (context, row) {
        final left = row * 2;
        final right = left + 1;
        return Padding(
          padding: const EdgeInsets.only(bottom: 12),
          child: Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Expanded(
                child: SignalCard(
                  signal: items[left],
                  margin: EdgeInsets.zero,
                  onTap: () => onOpen(items[left]),
                ),
              ),
              const SizedBox(width: 12),
              Expanded(
                child: right < items.length
                    ? SignalCard(
                        signal: items[right],
                        margin: EdgeInsets.zero,
                        onTap: () => onOpen(items[right]),
                      )
                    : const SizedBox.shrink(),
              ),
            ],
          ),
        );
      },
    );
  }
}
