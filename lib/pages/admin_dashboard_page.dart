import 'package:flutter/material.dart';
import '../services/cloudflare_api_client.dart';
class AdminDashboardPage extends StatefulWidget { const AdminDashboardPage({super.key, required this.username, this.isOwner = false}); final String username; final bool isOwner; @override State<AdminDashboardPage> createState() => _AdminDashboardPageState(); }
class _AdminDashboardPageState extends State<AdminDashboardPage> {
  final _api = CloudflareApiClient(); late Future<List<Map<String, dynamic>>> _requests; late Future<List<Map<String, dynamic>>> _staff; String _role = 'editor'; bool _busy = false;
  @override void initState() { super.initState(); _reload(); }
  void _reload() { _requests = _api.pendingRequests(); _staff = _api.staff(); }
  Future<void> _refresh() async { setState(_reload); await Future.wait([_requests, _staff]); }
  Future<void> _decide(String id, bool approve) async {
    setState(() => _busy = true); try { await _api.decideRequest(id: id, approve: approve, role: _role); if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(approve ? 'تم اعتماد طلب المشرف.' : 'تم رفض الطلب.'))); await _refresh();
    } on CloudflareApiException catch (error) { if (mounted) ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(error.message))); }
    finally { if (mounted) setState(() => _busy = false); }
  }
  Future<void> _setActive(Map<String, dynamic> member, bool active) async { try { await _api.updateStaff(id: member['id'] as String, active: active); await _refresh(); } on CloudflareApiException catch (error) { if (mounted) ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(error.message))); } }
  bool _botBusy = false;
  String? _botMessage;
  Future<void> _activateBot() async {
    if (_botBusy) return;
    setState(() { _botBusy = true; _botMessage = null; });
    try {
      final result = await _api.activateTelegramBot();
      if (!mounted) return;
      setState(() => _botMessage = result['ok'] == true
          ? 'البوت متصل وجاهز للتحكم.'
          : 'تعذر تأكيد تفعيل البوت. حاول مرة أخرى.');
    } on CloudflareApiException catch (error) {
      if (mounted) setState(() => _botMessage = error.message);
    } catch (_) {
      if (mounted) setState(() => _botMessage = 'تعذر الاتصال بواجهة تيليجرام.');
    } finally {
      if (mounted) setState(() => _botBusy = false);
    }
  }
  Future<void> _logout() async { await _api.logout(); if (mounted) Navigator.of(context).pop(); }
  @override Widget build(BuildContext context) => Directionality(textDirection: TextDirection.rtl, child: Scaffold(
    appBar: AppBar(title: const Text('لوحة الإدارة'), actions: [IconButton(tooltip: 'تسجيل الخروج', onPressed: _logout, icon: const Icon(Icons.logout_rounded))]),
    body: RefreshIndicator(onRefresh: _refresh, child: ListView(padding: const EdgeInsets.all(16), children: [
      Card(child: ListTile(leading: const CircleAvatar(child: Icon(Icons.verified_user_outlined)), title: Text('أهلًا ' + widget.username, style: const TextStyle(fontWeight: FontWeight.w800)), subtitle: const Text('إدارة طلبات الانضمام وحسابات الفريق'))),
      const SizedBox(height: 12),
      if (widget.isOwner) Card(child: Padding(padding: const EdgeInsets.all(14), child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
        const Text('اتصال بوت تيليجرام', style: TextStyle(fontWeight: FontWeight.w800)),
        const SizedBox(height: 6),
        const Text('تفعيل البوت منفصل عن تسجيل المالك. إذا تعذر الاتصال أثناء التأسيس، أعد المحاولة من هنا.'),
        if (_botMessage != null) ...[const SizedBox(height: 8), Text(_botMessage!, style: const TextStyle(color: Colors.white70))],
        const SizedBox(height: 10),
        Align(alignment: Alignment.centerLeft, child: OutlinedButton.icon(
          onPressed: _botBusy ? null : _activateBot,
          icon: _botBusy ? const SizedBox(width: 16, height: 16, child: CircularProgressIndicator(strokeWidth: 2)) : const Icon(Icons.sync_rounded),
          label: Text(_botBusy ? 'جارٍ التفعيل...' : 'تفعيل البوت / إعادة المحاولة'),
        )),
      ]))),
      const SizedBox(height: 14), const Text('طلبات انضمام المشرفين', style: TextStyle(fontSize: 18, fontWeight: FontWeight.w900)), const SizedBox(height: 8),
      FutureBuilder<List<Map<String, dynamic>>>(future: _requests, builder: (context, snapshot) {
        if (snapshot.hasError) return const Text('تعذر تحميل الطلبات أو لا تملك صلاحية عرضها.'); if (!snapshot.hasData) return const Center(child: CircularProgressIndicator());
        if (snapshot.data!.isEmpty) return const Card(child: Padding(padding: EdgeInsets.all(16), child: Text('لا توجد طلبات معلّقة.')));
        return Column(children: snapshot.data!.map((item) => Card(child: Padding(padding: const EdgeInsets.all(12), child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
          Text(item['username'] as String? ?? 'بدون اسم', style: const TextStyle(fontWeight: FontWeight.w800, fontSize: 16)), const SizedBox(height: 8),
          DropdownButtonFormField<String>(value: _role, decoration: const InputDecoration(labelText: 'الدور', border: OutlineInputBorder()), items: const [
            DropdownMenuItem(value: 'administrator', child: Text('مدير')), DropdownMenuItem(value: 'editor', child: Text('محرر')), DropdownMenuItem(value: 'moderator', child: Text('مشرف تعليقات')), DropdownMenuItem(value: 'viewer', child: Text('مشاهدة فقط'))
          ], onChanged: _busy ? null : (value) => setState(() => _role = value ?? 'editor')), const SizedBox(height: 10),
          Row(children: [Expanded(child: OutlinedButton(onPressed: _busy ? null : () => _decide(item['id'] as String, false), child: const Text('رفض'))), const SizedBox(width: 8), Expanded(child: FilledButton(onPressed: _busy ? null : () => _decide(item['id'] as String, true), child: const Text('اعتماد')))]),
        ])))).toList());
      }),
      const SizedBox(height: 20), const Text('فريق العمل', style: TextStyle(fontSize: 18, fontWeight: FontWeight.w900)), const SizedBox(height: 8),
      FutureBuilder<List<Map<String, dynamic>>>(future: _staff, builder: (context, snapshot) {
        if (snapshot.hasError) return const Text('قائمة الفريق متاحة للمالك فقط.'); if (!snapshot.hasData) return const Center(child: CircularProgressIndicator());
        return Column(children: snapshot.data!.map((member) { final isOwner = member['role'] == 'owner'; final active = member['active'] == 1 || member['active'] == true;
          return Card(child: SwitchListTile(value: isOwner || active, onChanged: isOwner ? null : (value) => _setActive(member, value), title: Text(member['username'] as String? ?? ''), subtitle: Text(isOwner ? 'المالك' : (member['role'].toString() + ' • ' + (active ? 'نشط' : 'معطّل')))));
        }).toList());
      }),
    ])),
  ));
}