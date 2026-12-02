import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:http/http.dart' as http;

import '../app_state.dart';
import '../format.dart';
import '../models.dart';
import '../realtime.dart';
import '../responsive.dart';
import '../theme.dart';
import '../widgets.dart';
import 'profile_screen.dart';
import 'room_chat_screen.dart';

class RoomsScreen extends StatefulWidget {
  const RoomsScreen({super.key});

  @override
  State<RoomsScreen> createState() => _RoomsScreenState();
}

class _RoomsScreenState extends State<RoomsScreen> {
  static const _labels = ['Open', 'Closed'];

  int _filter = 0;
  List<Room> _rooms = const [];
  final Map<int, bool> _roomOpen = {};
  bool _loading = true;
  String? _error;
  int _request = 0;
  VoidCallback? _unbind;

  @override
  void initState() {
    super.initState();
    _load();
    _unbind = realtime.bind({AtgScope.rooms}, _load);
  }

  @override
  void dispose() {
    _unbind?.call();
    super.dispose();
  }

  Future<void> _load() async {
    final request = ++_request;
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final uri = Uri.parse('${session.server}api/rooms');
      final headers = <String, String>{
        if ((session.token ?? '').isNotEmpty)
          'Authorization': 'Bearer ${session.token}',
      };
      final response = await http.get(uri, headers: headers);
      if (response.statusCode < 200 || response.statusCode >= 300) {
        throw Exception('Could not load rooms (${response.statusCode})');
      }
      final data = jsonDecode(response.body);
      if (data is! List) throw const FormatException('Invalid rooms response');
      final rows = data
          .whereType<Map>()
          .map((row) => row.cast<String, dynamic>())
          .toList();
      final rooms = rows.map(Room.fromJson).toList();
      if (!mounted || request != _request) return;
      setState(() {
        _rooms = rooms;
        _roomOpen
          ..clear()
          ..addEntries(rows.map((row) => MapEntry(
                int.tryParse('${row['id']}') ?? 0,
                row['open'] != false,
              )));
      });
    } catch (error, stackTrace) {
      debugPrint('Could not load chat rooms: $error\n$stackTrace');
      if (!mounted || request != _request) return;
      setState(() => _error = 'Could not load chat rooms. Try again.');
    } finally {
      if (mounted && request == _request) setState(() => _loading = false);
    }
  }

  Future<void> _setRoomOpen(Room room, bool open) async {
    try {
      final response = await http.patch(
        Uri.parse('${session.server}api/admin/rooms/${room.id}/status'),
        headers: {
          'Content-Type': 'application/json',
          if ((session.token ?? '').isNotEmpty)
            'Authorization': 'Bearer ${session.token}',
        },
        body: jsonEncode({'open': open}),
      );
      if (response.statusCode < 200 || response.statusCode >= 300) {
        throw Exception('Could not update room status (${response.statusCode})');
      }
      if (!mounted) return;
      showToast(context, '${room.name} ${open ? 'opened' : 'closed'}');
      await _load();
    } catch (error, stackTrace) {
      debugPrint('Could not update room status: $error\n$stackTrace');
      if (mounted) showMessage(context, 'Could not update room', error.toString());
    }
  }

  void _openRoom(Room room) {
    if (room.locked) {
      showMessage(
        context,
        room.name,
        '${membershipLabel(room.requiredMembership)} members only. Buy the membership from your profile, '
        'attach your payment proof, and the administrator unlocks the room after reviewing it.',
      );
      return;
    }
    if (_roomOpen[room.id] == false && !session.isAdmin) {
      showMessage(context, room.name, 'This room is closed.');
      return;
    }
    Navigator.of(context).push(MaterialPageRoute(
      builder: (_) => RoomChatScreen(roomId: room.id, roomName: room.name),
    ));
  }

  @override
  Widget build(BuildContext context) {
    final visibleRooms = _rooms
        .where((room) => (_roomOpen[room.id] ?? true) == (_filter == 0))
        .toList();
    return SafeArea(
      bottom: false,
      child: PageBody(
        maxWidth: 980,
        child: Column(
          children: [
            TabHeader(
              title: 'Community',
              subtitle: 'Chat rooms',
              onBell: () => notifyAllCaughtUp(context),
              onAvatar: () => Navigator.of(context).push(
                MaterialPageRoute(builder: (_) => const ProfileScreen()),
              ),
            ),
            Padding(
              padding: const EdgeInsets.fromLTRB(16, 10, 16, 8),
              child: AtgChipRow(
                labels: _labels,
                selected: _filter,
                onSelected: (index) {
                  if (index == _filter) return;
                  setState(() => _filter = index);
                },
              ),
            ),
            Expanded(
              child: RefreshIndicator(
                color: AtgColors.primary,
                backgroundColor: Theme.of(context).colorScheme.surface,
                onRefresh: _load,
                child: _loading && _rooms.isEmpty
                    ? ListView(
                        physics: const AlwaysScrollableScrollPhysics(),
                        children: const [LoadingBlock()],
                      )
                    : _error != null
                        ? ListView(
                            physics: const AlwaysScrollableScrollPhysics(),
                            padding: const EdgeInsets.only(top: 30),
                            children: [
                              EmptyState(
                                title: 'Could not load rooms',
                                message: _error!,
                                icon: Icons.cloud_off_outlined,
                              ),
                              Padding(
                                padding: const EdgeInsets.symmetric(horizontal: 24),
                                child: OutlineButton(label: 'Try again', onPressed: _load),
                              ),
                            ],
                          )
                        : visibleRooms.isEmpty
                            ? ListView(
                                physics: const AlwaysScrollableScrollPhysics(),
                                padding: const EdgeInsets.only(top: 30),
                                children: [
                                  EmptyState(
                                    title: 'No ${_filter == 0 ? 'open' : 'closed'} rooms',
                                    message: _filter == 0
                                        ? 'There are no open chat rooms right now.'
                                        : 'There are no closed chat rooms right now.',
                                    icon: Icons.forum_outlined,
                                  ),
                                ],
                              )
                            : ListView.separated(
                                physics: const AlwaysScrollableScrollPhysics(),
                                padding: const EdgeInsets.fromLTRB(16, 8, 16, 100),
                                itemCount: visibleRooms.length,
                                separatorBuilder: (_, _) => const SizedBox(height: 10),
                                itemBuilder: (context, index) {
                                  final room = visibleRooms[index];
                                  final isOpen = _roomOpen[room.id] ?? true;
                                  return SurfaceCard(
                                    padding: const EdgeInsets.all(14),
                                    onTap: () => _openRoom(room),
                                    child: Row(
                                      children: [
                                        Expanded(
                                          child: Column(
                                            crossAxisAlignment: CrossAxisAlignment.start,
                                            children: [
                                              Row(
                                                children: [
                                                  Expanded(
                                                    child: Text(
                                                      room.name,
                                                      maxLines: 1,
                                                      overflow: TextOverflow.ellipsis,
                                                      style: AtgText.h3,
                                                    ),
                                                  ),
                                                  if (room.locked)
                                                    Icon(Icons.lock_outline_rounded,
                                                        size: 15, color: AtgColors.gold),
                                                  const SizedBox(width: 8),
                                                  Text(
                                                    isOpen ? 'OPEN' : 'CLOSED',
                                                    style: AtgText.tiny.copyWith(
                                                      color: isOpen ? AtgColors.greenText : AtgColors.muted,
                                                      fontWeight: FontWeight.w800,
                                                    ),
                                                  ),
                                                ],
                                              ),
                                              if (room.description.isNotEmpty) ...[
                                                const SizedBox(height: 4),
                                                Text(room.description, style: AtgText.small),
                                              ],
                                              const SizedBox(height: 6),
                                              Text(
                                                room.preview.isNotEmpty
                                                    ? room.preview
                                                    : 'No messages yet',
                                                maxLines: 2,
                                                overflow: TextOverflow.ellipsis,
                                                style: AtgText.tiny,
                                              ),
                                            ],
                                          ),
                                        ),
                                        if (session.isAdmin)
                                          IconButton(
                                            tooltip: isOpen ? 'Close room' : 'Open room',
                                            onPressed: () => _setRoomOpen(room, !isOpen),
                                            icon: Icon(isOpen
                                                ? Icons.lock_outline_rounded
                                                : Icons.lock_open_rounded),
                                          ),
                                      ],
                                    ),
                                  );
                                },
                              ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}
