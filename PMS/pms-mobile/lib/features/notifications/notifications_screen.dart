import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/network/models.dart';
import '../../core/providers.dart';

/// Factory-scoped in-app notification inbox with unread filtering and mark-read actions.
class NotificationsScreen extends ConsumerStatefulWidget {
  const NotificationsScreen({super.key});

  @override
  ConsumerState<NotificationsScreen> createState() => _NotificationsScreenState();
}

class _NotificationsScreenState extends ConsumerState<NotificationsScreen> {
  List<NotificationItem> _items = const [];
  bool _unreadOnly = false;
  bool _loading = true;
  String? _error;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final rows = await ref.read(apiProvider).notifications(unreadOnly: _unreadOnly ? true : null);
      if (!mounted) return;
      setState(() {
        _items = rows;
        _loading = false;
      });
    } catch (e) {
      if (!mounted) return;
      setState(() {
        _error = e.toString();
        _loading = false;
      });
    }
  }

  Future<void> _markRead(String id) async {
    await ref.read(apiProvider).markNotificationRead(id);
    await _load();
  }

  Future<void> _markAllRead() async {
    await ref.read(apiProvider).markAllNotificationsRead();
    await _load();
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: const Text('Notifications'),
        actions: [
          TextButton(
            onPressed: _items.any((n) => n.isUnread) ? _markAllRead : null,
            child: const Text('Mark all read'),
          ),
          IconButton(tooltip: 'Refresh', icon: const Icon(Icons.refresh), onPressed: _load),
        ],
      ),
      body: Column(
        children: [
          SwitchListTile(
            title: const Text('Unread only'),
            value: _unreadOnly,
            onChanged: (v) {
              setState(() => _unreadOnly = v);
              _load();
            },
          ),
          if (_error != null)
            Padding(
              padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 8),
              child: Text(_error!, style: TextStyle(color: Theme.of(context).colorScheme.error)),
            ),
          Expanded(
            child: _loading
                ? const Center(child: CircularProgressIndicator())
                : _items.isEmpty
                    ? const Center(child: Text('No notifications'))
                    : ListView(
                        padding: const EdgeInsets.all(16),
                        children: [
                          for (final n in _items)
                            Card(
                              child: ListTile(
                                leading: Icon(n.isUnread ? Icons.notifications_active : Icons.notifications_none),
                                title: Text(n.title),
                                subtitle: Text('${n.type} · ${n.body}'),
                                trailing: n.isUnread
                                    ? TextButton(
                                        onPressed: () => _markRead(n.id),
                                        child: const Text('Mark read'),
                                      )
                                    : const Text('Read'),
                              ),
                            ),
                        ],
                      ),
          ),
        ],
      ),
    );
  }
}
