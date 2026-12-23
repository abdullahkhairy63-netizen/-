import 'package:flutter/material.dart';

import '../services/supabase_staff_api_client.dart';
import 'admin_login_page.dart';

class StaffAccessPage extends StatefulWidget {
  const StaffAccessPage({super.key});

  @override
  State<StaffAccessPage> createState() => _StaffAccessPageState();
}

class _StaffAccessPageState extends State<StaffAccessPage> {
  final _username = TextEditingController();
  final _accountPassword = TextEditingController();
  final _sharedPassword = TextEditingController();
  final _api = SupabaseStaffApiClient();
  bool _busy = false;
  bool _obscureAccount = true;
  bool _obscureShared = true;
  String? _message;
  bool _success = false;

  @override
  void dispose() {
    _username.dispose();
    _accountPassword.dispose();
    _sharedPassword.dispose();
    super.dispose();
  }

  Future<void> _submit() async {
    if (_busy) return;
    final username = _username.text.trim();
    if (!RegExp(r'^[a-zA-Z0-9_.-]{3,24}$').hasMatch(username)) {
      setState(() => _message = 'اسم المستخدم من 3 إلى 24 حرفًا إنجليزيًا أو رقمًا.');
      return;
    }
    if (_accountPassword.text.length < 12 || _accountPassword.text.length > 128) {
      setState(() => _message = 'كلمة مرور حسابك يجب أن تكون من 12 إلى 128 حرفًا.');
      return;
    }
    if (_sharedPassword.text.isEmpty) {
      setState(() => _message = 'أدخل كلمة مرور الفريق المشتركة.');
      return;
    }
    setState(() { _busy = true; _message = null; _success = false; });
    try {
      await _api.submitStaffRequest(
        username: username,
        password: _accountPassword.text,
        sharedPassword: _sharedPassword.text,
      );
      if (!mounted) return;
      _accountPassword.clear();
      _sharedPassword.clear();
      setState(() {
        _success = true;
        _message = 'تم إرسال طلبك. لن تتمكن من الدخول قبل موافقة الإدارة وتفعيل الحساب.';
      });
    } on SupabaseStaffApiException catch (error) {
      if (mounted) setState(() => _message = error.message);
    } catch (_) {
      if (mounted) setState(() => _message = 'تعذر إرسال الطلب. تحقق من الاتصال وحاول مجددًا.');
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
            const Icon(Icons.admin_panel_settings_outlined, size: 54, color: Color(0xFF8CB9FF)),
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
              controller: _accountPassword,
              obscureText: _obscureAccount,
              textInputAction: TextInputAction.next,
              decoration: InputDecoration(
                labelText: 'كلمة مرور حسابك',
                helperText: 'كلمة خاصة بحسابك، لا تشاركها مع بقية الفريق (12 حرفًا على الأقل).',
                border: const OutlineInputBorder(),
                prefixIcon: const Icon(Icons.lock_outline_rounded),
                suffixIcon: IconButton(
                  onPressed: () => setState(() => _obscureAccount = !_obscureAccount),
                  icon: Icon(_obscureAccount ? Icons.visibility_outlined : Icons.visibility_off_outlined),
                ),
              ),
            ),
            const SizedBox(height: 12),
            TextField(
              controller: _sharedPassword,
              obscureText: _obscureShared,
              textInputAction: TextInputAction.done,
              onSubmitted: (_) => _busy ? null : _submit(),
              decoration: InputDecoration(
                labelText: 'كلمة مرور الفريق المشتركة',
                helperText: 'تُستخدم للتحقق من أن طلب الانضمام صادر من شخص ضمن الفريق.',
                border: const OutlineInputBorder(),
                prefixIcon: const Icon(Icons.group_outlined),
                suffixIcon: IconButton(
                  onPressed: () => setState(() => _obscureShared = !_obscureShared),
                  icon: Icon(_obscureShared ? Icons.visibility_outlined : Icons.visibility_off_outlined),
                ),
              ),
            ),
            const SizedBox(height: 14),
            FilledButton.icon(
              onPressed: _busy ? null : _submit,
              icon: _busy
                  ? const SizedBox(width: 18, height: 18, child: CircularProgressIndicator(strokeWidth: 2))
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
              'تُدار الحسابات والجلسات عبر Supabase. لا تُحفظ كلمات المرور داخل التطبيق، ولا يحصل أي حساب على صلاحية قبل الموافقة.',
              style: TextStyle(color: Colors.white54, fontSize: 12, height: 1.5),
            ),
          ],
        ),
      ),
    );
  }
}
