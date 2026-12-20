import 'package:flutter/material.dart';

import '../services/cloudflare_api_client.dart';
import 'admin_login_page.dart';

class StaffAccessPage extends StatefulWidget {
  const StaffAccessPage({super.key});

  @override
  State<StaffAccessPage> createState() => _StaffAccessPageState();
}

class _StaffAccessPageState extends State<StaffAccessPage> {
  final _username = TextEditingController();
  final _password = TextEditingController();
  final _api = CloudflareApiClient();
  bool _busy = false;
  bool _obscure = true;
  String? _message;
  bool _success = false;

  @override
  void dispose() {
    _username.dispose();
    _password.dispose();
    super.dispose();
  }

  Future<void> _submit() async {
    if (_busy) return;
    if (_username.text.trim().length < 3 ||
        !RegExp(r'^[a-zA-Z0-9_.-]{3,24}$').hasMatch(_username.text.trim())) {
      setState(() => _message = 'اسم المستخدم من 3 إلى 24 حرفًا إنجليزيًا أو رقمًا.');
      return;
    }
    if (_password.text.length < 12) {
      setState(() => _message = 'كلمة المرور يجب ألا تقل عن 12 حرفًا.');
      return;
    }
    setState(() { _busy = true; _message = null; _success = false; });
    try {
      await _api.submitStaffRequest(username: _username.text, password: _password.text);
      if (!mounted) return;
      _password.clear();
      setState(() {
        _success = true;
        _message = 'تم إرسال طلبك. لن تتمكن من الدخول قبل موافقة المالك وتفعيل حسابك.';
      });
    } on CloudflareApiException catch (error) {
      if (mounted) setState(() => _message = error.message);
    } catch (_) {
      if (mounted) setState(() => _message = 'تعذر إرسال الطلب. حاول مرة أخرى.');
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    return Directionality(
      textDirection: TextDirection.rtl,
      child: Scaffold(
        appBar: AppBar(title: const Text('إدارة التطبيق')),
        body: ListView(
          padding: const EdgeInsets.all(20),
          children: [
            const Icon(Icons.admin_panel_settings_outlined,
                size: 54, color: Color(0xFF8CB9FF)),
            const SizedBox(height: 14),
            const Text('فريق المتحري الصغير',
                textAlign: TextAlign.center,
                style: TextStyle(fontSize: 21, fontWeight: FontWeight.w900)),
            const SizedBox(height: 8),
            const Text(
              'المستخدم العادي لا يحتاج إلى حساب. هذه الصفحة مخصصة للمشرفين وطلبات الانضمام فقط.',
              textAlign: TextAlign.center,
              style: TextStyle(color: Colors.white70, height: 1.6),
            ),
            const SizedBox(height: 22),
            FilledButton.tonalIcon(
              onPressed: () => Navigator.of(context).push(
                MaterialPageRoute<void>(builder: (_) => const AdminLoginPage()),
              ),
              icon: const Icon(Icons.login_rounded),
              label: const Text('تسجيل دخول الإدارة'),
            ),
            const Divider(height: 34),
            const Text('طلب الانضمام لفريق الإدارة',
                style: TextStyle(fontSize: 17, fontWeight: FontWeight.w800)),
            const SizedBox(height: 12),
            TextField(
              controller: _username,
              textDirection: TextDirection.ltr,
              autocorrect: false,
              textInputAction: TextInputAction.next,
              decoration: const InputDecoration(
                labelText: 'اسم المستخدم',
                hintText: 'مثال: editor_01',
                border: OutlineInputBorder(),
                prefixIcon: Icon(Icons.person_outline_rounded),
              ),
            ),
            const SizedBox(height: 12),
            TextField(
              controller: _password,
              obscureText: _obscure,
              textInputAction: TextInputAction.done,
              onSubmitted: (_) => _busy ? null : _submit(),
              decoration: InputDecoration(
                labelText: 'كلمة المرور التي ستستخدمها بعد الموافقة',
                helperText: '12 حرفًا على الأقل. لا تشاركها مع أي شخص.',
                border: const OutlineInputBorder(),
                prefixIcon: const Icon(Icons.lock_outline_rounded),
                suffixIcon: IconButton(
                  onPressed: () => setState(() => _obscure = !_obscure),
                  icon: Icon(_obscure ? Icons.visibility_outlined : Icons.visibility_off_outlined),
                ),
              ),
            ),
            const SizedBox(height: 14),
            FilledButton.icon(
              onPressed: _busy ? null : _submit,
              icon: _busy
                  ? const SizedBox(width: 18, height: 18,
                      child: CircularProgressIndicator(strokeWidth: 2))
                  : const Icon(Icons.send_rounded),
              label: Text(_busy ? 'جارٍ الإرسال...' : 'إرسال طلب الموافقة'),
            ),
            if (_message != null) ...[
              const SizedBox(height: 14),
              Card(
                color: _success ? const Color(0xFF153B31) : const Color(0xFF172642),
                child: Padding(
                  padding: const EdgeInsets.all(14),
                  child: Text(_message!, textAlign: TextAlign.center),
                ),
              ),
            ],
            const SizedBox(height: 16),
            const Text(
              'كلمة المرور تُرسل عبر HTTPS إلى Cloudflare وتُخزّن كبصمة مشفّرة مع salt عشوائي. الطلب لا يمنح أي صلاحية قبل موافقة المالك.',
              style: TextStyle(color: Colors.white54, fontSize: 12, height: 1.5),
            ),
          ],
        ),
      ),
    );
  }
}
