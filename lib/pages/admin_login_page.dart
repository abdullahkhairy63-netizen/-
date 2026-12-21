import 'package:flutter/material.dart';
import 'owner_setup_page.dart';
import '../services/cloudflare_api_client.dart';
import 'admin_dashboard_page.dart';
class AdminLoginPage extends StatefulWidget { const AdminLoginPage({super.key}); @override State<AdminLoginPage> createState() => _AdminLoginPageState(); }
class _AdminLoginPageState extends State<AdminLoginPage> {
  final _username = TextEditingController(); final _password = TextEditingController(); final _api = CloudflareApiClient();
  bool _busy = false; bool _obscure = true; String? _error;
  @override void dispose() { _username.dispose(); _password.dispose(); super.dispose(); }
  Future<void> _login() async {
    if (_busy) return; setState(() { _busy = true; _error = null; });
    try { final user = await _api.login(username: _username.text, password: _password.text); if (!mounted) return;
      Navigator.of(context).pushReplacement(MaterialPageRoute<void>(builder: (_) => AdminDashboardPage(username: user['username'] as String? ?? '', isOwner: user['role'] == 'owner')));
    } on CloudflareApiException catch (error) { if (mounted) setState(() => _error = error.message); }
    catch (_) { if (mounted) setState(() => _error = 'تعذر تسجيل الدخول. حاول مرة أخرى.'); }
    finally { if (mounted) setState(() => _busy = false); }
  }
  @override Widget build(BuildContext context) => Directionality(textDirection: TextDirection.rtl, child: Scaffold(
    appBar: AppBar(title: const Text('دخول الإدارة')),
    body: ListView(padding: const EdgeInsets.all(20), children: [
      const SizedBox(height: 28), const Icon(Icons.admin_panel_settings_rounded, size: 58, color: Color(0xFF8CB9FF)), const SizedBox(height: 14),
      const Text('مرحبًا بعودتك', textAlign: TextAlign.center, style: TextStyle(fontSize: 23, fontWeight: FontWeight.w900)),
      const SizedBox(height: 8), const Text('الدخول مخصص للمشرفين المعتمدين فقط.', textAlign: TextAlign.center, style: TextStyle(color: Colors.white60)),
      const SizedBox(height: 28), TextField(controller: _username, textDirection: TextDirection.ltr, textInputAction: TextInputAction.next, autocorrect: false, decoration: const InputDecoration(labelText: 'اسم المستخدم', border: OutlineInputBorder())),
      const SizedBox(height: 14), TextField(controller: _password, obscureText: _obscure, textInputAction: TextInputAction.done, onSubmitted: (_) => _login(), decoration: InputDecoration(labelText: 'كلمة المرور', border: const OutlineInputBorder(), suffixIcon: IconButton(onPressed: () => setState(() => _obscure = !_obscure), icon: Icon(_obscure ? Icons.visibility_outlined : Icons.visibility_off_outlined)))),
      if (_error != null) ...[const SizedBox(height: 12), Text(_error!, textAlign: TextAlign.center, style: const TextStyle(color: Colors.redAccent))],
      const SizedBox(height: 18), FilledButton(onPressed: _busy ? null : _login, child: _busy ? const SizedBox(width: 18, height: 18, child: CircularProgressIndicator(strokeWidth: 2)) : const Text('تسجيل الدخول')),
      const SizedBox(height: 12),
      OutlinedButton.icon(
        onPressed: _busy ? null : () => Navigator.of(context).push(
          MaterialPageRoute<void>(builder: (_) => const OwnerSetupPage()),
        ),
        icon: const Icon(Icons.verified_user_outlined),
        label: const Text('إعداد المالك لأول مرة'),
      ),
      const SizedBox(height: 12), const Text('تتم المصادقة عبر خادم Cloudflare، ولا تُحفظ كلمة المرور داخل التطبيق.', textAlign: TextAlign.center, style: TextStyle(color: Colors.white38, fontSize: 12)),
    ]),
  ));
}