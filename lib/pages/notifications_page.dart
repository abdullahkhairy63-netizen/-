import 'package:flutter/material.dart';

import '../data/admin_content_repository.dart';

class NotificationsPage extends StatefulWidget {
  const NotificationsPage({super.key});

  @override
  State<NotificationsPage> createState() => _NotificationsPageState();
}

class _NotificationsPageState extends State<NotificationsPage> {
  late final Stream<List<Map<String, dynamic>>> _feed =
      AdminContentRepository().watchPublishedNotifications();

  @override
  Widget build(BuildContext context) {
    return StreamBuilder<List<Map<String, dynamic>>>(
      stream: _feed,
      builder: (context, snapshot) {
        if (snapshot.hasError) {
          return const Center(
            child: Padding(
              padding: EdgeInsets.all(24),
              child: Text('تعذر تحميل الإشعارات. تحقق من اتصال التطبيق بقاعدة البيانات.'),
            ),
          );
        }
        if (!snapshot.hasData) {
          return const Center(child: CircularProgressIndicator());
        }
        final items = snapshot.data!;
        if (items.isEmpty) {
          return const Center(
            child: Padding(
              padding: EdgeInsets.all(24),
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  Icon(Icons.notifications_none_rounded,
                      size: 48, color: Color(0xFF8CB9FF)),
                  SizedBox(height: 12),
                  Text('لا توجد إشعارات جديدة',
                      style: TextStyle(fontWeight: FontWeight.w800, fontSize: 18)),
                  SizedBox(height: 6),
                  Text('ستظهر هنا أخبار الإدارة والحلقات الجديدة عند نشرها.',
                      textAlign: TextAlign.center,
                      style: TextStyle(color: Colors.white60)),
                ],
              ),
            ),
          );
        }
        return ListView.separated(
          padding: const EdgeInsets.all(14),
          itemCount: items.length,
          separatorBuilder: (_, __) => const SizedBox(height: 8),
          itemBuilder: (context, index) {
            final item = items[index];
            final type = item['type'] == 'episode' ? 'حلقة جديدة' : 'منشور جديد';
            return Card(
              child: ListTile(
                leading: CircleAvatar(
                  backgroundColor: const Color(0xFF1D355B),
                  child: Icon(
                    item['type'] == 'episode'
                        ? Icons.play_circle_outline_rounded
                        : Icons.newspaper_rounded,
                    color: const Color(0xFFB9D7FF),
                  ),
                ),
                title: Text((item['title'] as String?) ?? type,
                    style: const TextStyle(fontWeight: FontWeight.w800)),
                subtitle: Text((item['body'] as String?) ?? ''),
                isThreeLine: true,
              ),
            );
          },
        );
      },
    );
  }
}
