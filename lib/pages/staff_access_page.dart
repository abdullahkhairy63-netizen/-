import 'package:firebase_auth/firebase_auth.dart';
import 'package:flutter/material.dart';

import '../data/staff_request_repository.dart';

class StaffAccessPage extends StatefulWidget {
  const StaffAccessPage({super.key});

  @override
  State<StaffAccessPage> createState() => _StaffAccessPageState();
}

class _StaffAccessPageState extends State<StaffAccessPage> {
  final _username = TextEditingController();
  final _repository = StaffRequestRepository();
  bool _busy = false;
  String? _message;
  bool _isApproved = false;

  @override
  void dispose() {
    _username.dispose();
    super.dispose();
  }

  Future<void> _submit() async {
    setState(() {
      _busy = true;
      _message = null;
    });
    try {
      final status = await _repository.submit(username: _username.text);
      if (!mounted) return;
      setState(() {
        _isApproved = status == 'approved';
        _message = _isApproved
            ? 'هذا الحساب معتمد بالفعل. افتح لوحة الإدارة بعد تسجيل دخول المشرف.'
            : 'تم إرسال طلبك. انتظر موافقة المالك أو المدير.';
      });
    } on FirebaseAuthException catch (error) {
      if (!mounted) return;
      setState(() => _message = _authMessage(error.code));
    } catch (error) {
      if (!mounted) return;
      setState(() => _message = error is FormatException
          ? error.message
          : 'تعذر إرسال الطلب. حاول مرة أخرى بعد التحقق من اتصال الإنترنت.');
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  String _authMessage(String code) {
    if (code == 'operation-not-allowed') {
      return 'يلزم تفعيل تسجيل الدخول المجهول من Firebase Authentication أولًا.';
    }
    if (code == 'network-request-failed') return 'تحقق من اتصال الإنترنت.';
    return 'تعذر بدء طلب الإدارة ($code).';
  }

  @override
  Widget build(BuildContext context) {
    return Directionality(
      textDirection: TextDirection.rtl,
      child: Scaffold(
        appBar: AppBar(title: const Text('طلب صلاحية مشرف')),
        body: ListView(
          padding: const EdgeInsets.all(20),
          children: [
            const Icon(Icons.admin_panel_settings_outlined,
                size: 54, color: Color(0xFF8CB9FF)),
            const SizedBox(height: 14),
            const Text(
              'طلب الانضمام لفريق الإدارة',
              textAlign: TextAlign.center,
              style: TextStyle(fontSize: 21, fontWeight: FontWeight.w900),
            ),
            const SizedBox(height: 8),
            const Text(
              'اكتب اسم المستخدم الذي سيظهر في لوحة الإدارة. لن تحصل على أي صلاحيات قبل موافقة المالك أو المدير.',
              textAlign: TextAlign.center,
              style: TextStyle(color: Colors.white70, height: 1.6),
            ),
            const SizedBox(height: 22),
            TextField(
              controller: _username,
              textDirection: TextDirection.ltr,
              textInputAction: TextInputAction.done,
              decoration: const InputDecoration(
                labelText: 'اسم المستخدم',
                hintText: 'مثال: editor_01',
                border: OutlineInputBorder(),
                prefixIcon: Icon(Icons.person_outline_rounded),
              ),
              onSubmitted: (_) => _busy ? null : _submit(),
            ),
            const SizedBox(height: 14),
            FilledButton.icon(
              onPressed: _busy ? null : _submit,
              icon: _busy
                  ? const SizedBox(
                      width: 18,
                      height: 18,
                      child: CircularProgressIndicator(strokeWidth: 2),
                    )
                  : const Icon(Icons.send_rounded),
              label: Text(_busy ? 'جارٍ الإرسال...' : 'إرسال طلب الموافقة'),
            ),
            if (_message != null) ...[
              const SizedBox(height: 14),
              Card(
                color: _isApproved
                    ? const Color(0xFF153B31)
                    : const Color(0xFF172642),
                child: Padding(
                  padding: const EdgeInsets.all(14),
                  child: Text(_message!, textAlign: TextAlign.center),
                ),
              ),
            ],
            const SizedBox(height: 18),
            const Text(
              'ملاحظة: طلب الانضمام لا يمنح صلاحيات. التحقق من كلمة المرور المشتركة يجب أن يتم عبر خادم موثوق، لذلك لم نضع كلمة المرور داخل التطبيق أو قاعدة البيانات.',
              style: TextStyle(color: Colors.white54, fontSize: 12, height: 1.5),
            ),
          ],
        ),
      ),
    );
  }
}
