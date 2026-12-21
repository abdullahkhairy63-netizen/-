import 'package:flutter/material.dart';

import '../services/cloudflare_api_client.dart';
import 'admin_dashboard_page.dart';

class OwnerSetupPage extends StatefulWidget {
  const OwnerSetupPage({super.key});

  @override
  State<OwnerSetupPage> createState() => _OwnerSetupPageState();
}

class _OwnerSetupPageState extends State<OwnerSetupPage> {
  final _formKey = GlobalKey<FormState>();
  final _bootstrap = TextEditingController();
  final _username = TextEditingController();
  final _password = TextEditingController();
  final _telegramId = TextEditingController();
  final _channelId = TextEditingController();
  final _invite = TextEditingController();
  final _api = CloudflareApiClient();
  bool _busy = false;
  bool _obscure = true;
  bool _checking = true;
  bool _setupAvailable = false;
  String? _statusMessage;
  String? _error;

  @override
  void initState() {
    super.initState();
    _checkStatus();
  }

  @override
  void dispose() {
    _bootstrap.dispose();
    _username.dispose();
    _password.dispose();
    _telegramId.dispose();
    _channelId.dispose();
    _invite.dispose();
    super.dispose();
  }

  Future<void> _checkStatus() async {
    setState(() { _checking = true; _statusMessage = null; });
    try {
      final status = await _api.setupStatus();
      if (!mounted) return;
      setState(() {
        _setupAvailable = status['owner_setup_available'] == true;
        _statusMessage = _setupAvailable
            ? 'الخادم جاهز لإنشاء حساب المالك.'
            : status['owner_initialized'] == true
                ? 'تم إنشاء حساب المالك بالفعل. استخدم تسجيل دخول الإدارة.'
                : 'إعداد التأسيس غير مكتمل في Cloudflare. راجع إعدادات الخادم.';
      });
    } on CloudflareApiException catch (e) {
      if (mounted) setState(() => _statusMessage = e.message);
    } catch (_) {
      if (mounted) setState(() => _statusMessage = 'تعذر فحص حالة الخادم.');
    } finally {
      if (mounted) setState(() => _checking = false);
    }
  }

  String? _required(String? value) =>
      value == null || value.trim().isEmpty ? 'هذا الحقل مطلوب.' : null;

  Future<void> _createOwner() async {
    if (_busy || !_setupAvailable || !_formKey.currentState!.validate()) return;
    setState(() { _busy = true; _error = null; });
    try {
      final result = await _api.setupOwner(
        bootstrapToken: _bootstrap.text.trim(),
        username: _username.text,
        password: _password.text,
        telegramUserId: _telegramId.text,
        storageChatId: _channelId.text,
        storageInviteLink: _invite.text,
      );
      final user = await _api.login(username: _username.text, password: _password.text);
      if (!mounted) return;
      final botActive = result['bot_activation'] == 'active';
      final messenger = ScaffoldMessenger.of(context);
      Navigator.of(context).pushReplacement(
        MaterialPageRoute<void>(
          builder: (_) => AdminDashboardPage(username: user['username'] as String? ?? _username.text, isOwner: true),
        ),
      );
      messenger.showSnackBar(
        SnackBar(content: Text(botActive
            ? 'تم إنشاء حساب المالك وتفعيل البوت بنجاح.'
            : 'تم إنشاء الحساب. البوت لم يتصل بعد؛ يمكنك إعادة تفعيله من لوحة الإدارة.')),
      );
    } on CloudflareApiException catch (e) {
      if (mounted) setState(() => _error = e.message);
    } catch (_) {
      if (mounted) setState(() => _error = 'تعذر إكمال التأسيس. إذا تم إنشاء الحساب بالفعل، ارجع وسجّل الدخول.');
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) => Directionality(
    textDirection: TextDirection.rtl,
    child: Scaffold(
      appBar: AppBar(
        title: const Text('إعداد حساب المالك'),
        actions: [IconButton(onPressed: _checking || _busy ? null : _checkStatus, icon: const Icon(Icons.refresh_rounded))],
      ),
      body: ListView(
        padding: const EdgeInsets.all(18),
        children: [
          const Icon(Icons.manage_accounts_rounded, size: 52, color: Color(0xFF8CB9FF)),
          const SizedBox(height: 12),
          const Text('إنشاء حساب المالك لأول مرة',
            textAlign: TextAlign.center,
            style: TextStyle(fontSize: 21, fontWeight: FontWeight.w900)),
          const SizedBox(height: 8),
          const Text(
            'التسجيل لا ينتظر نجاح Webhook. يلزم إضافة بوت تيليجرام كمشرف بالقناة أولًا للتحقق من ملكيتها، ثم يُنشأ الحساب ويُفعّل البوت بعد ذلك.',
            textAlign: TextAlign.center,
            style: TextStyle(color: Colors.white70, height: 1.55),
          ),
          const SizedBox(height: 14),
          Card(child: Padding(
            padding: const EdgeInsets.all(12),
            child: Row(children: [
              if (_checking) const SizedBox(width: 18, height: 18, child: CircularProgressIndicator(strokeWidth: 2))
              else Icon(_setupAvailable ? Icons.check_circle_outline : Icons.info_outline,
                color: _setupAvailable ? Colors.greenAccent : Colors.orangeAccent),
              const SizedBox(width: 10),
              Expanded(child: Text(_statusMessage ?? 'جارٍ فحص حالة التأسيس...')),
            ]),
          )),
          const SizedBox(height: 16),
          Form(
            key: _formKey,
            child: Column(children: [
              _field(_bootstrap, 'رمز التأسيس لمرة واحدة', required: true, secret: true),
              _field(_username, 'اسم المستخدم (3–24 حرفًا)', required: true),
              _field(_password, 'كلمة المرور (12 حرفًا على الأقل)', required: true, secret: true),
              _field(_telegramId, 'معرّف حساب تيليجرام الرقمي', required: true, numeric: true),
              _field(_channelId, 'معرّف قناة التخزين (يبدأ بـ -100)', required: true, numeric: false),
              _field(_invite, 'رابط دعوة القناة الخاصة', required: true),
            ]),
          ),
          if (_error != null) ...[
            const SizedBox(height: 12),
            Text(_error!, textAlign: TextAlign.center, style: const TextStyle(color: Colors.redAccent)),
          ],
          const SizedBox(height: 18),
          FilledButton.icon(
            onPressed: _busy || _checking || !_setupAvailable ? null : _createOwner,
            icon: _busy
                ? const SizedBox(width: 18, height: 18, child: CircularProgressIndicator(strokeWidth: 2))
                : const Icon(Icons.verified_user_rounded),
            label: Text(_busy ? 'جارٍ إنشاء الحساب...' : 'تفعيل القناة وإنشاء حساب المالك'),
          ),
          const SizedBox(height: 12),
          const Text(
            'لا تضع رمز التأسيس أو أي مفاتيح سرية في رسائل أو صور عامة. لا تشارك كلمة المرور مع أي شخص.',
            textAlign: TextAlign.center,
            style: TextStyle(color: Colors.white38, fontSize: 12, height: 1.5),
          ),
        ],
      ),
    ),
  );

  Widget _field(
    TextEditingController controller,
    String label, {
    bool required = false,
    bool secret = false,
    bool numeric = false,
  }) => Padding(
    padding: const EdgeInsets.only(bottom: 12),
    child: TextFormField(
      controller: controller,
      obscureText: secret && (identical(controller, _password) ? _obscure : true),
      keyboardType: numeric ? TextInputType.number : TextInputType.text,
      textDirection: numeric || identical(controller, _username) ? TextDirection.ltr : TextDirection.rtl,
      autocorrect: false,
      validator: required ? _required : null,
      decoration: InputDecoration(
        labelText: label,
        border: const OutlineInputBorder(),
        suffixIcon: identical(controller, _password)
            ? IconButton(
                onPressed: () => setState(() => _obscure = !_obscure),
                icon: Icon(_obscure ? Icons.visibility_outlined : Icons.visibility_off_outlined),
              )
            : null,
      ),
    ),
  );
}
