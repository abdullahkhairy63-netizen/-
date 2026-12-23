import 'dart:convert';

import 'package:flutter_secure_storage/flutter_secure_storage.dart';
import 'package:http/http.dart' as http;

class SupabaseStaffApiException implements Exception {
  const SupabaseStaffApiException(this.message, {this.statusCode});
  final String message;
  final int? statusCode;
  @override
  String toString() => message;
}

class SupabaseStaffApiClient {
  SupabaseStaffApiClient({http.Client? client, FlutterSecureStorage? storage})
      : _client = client ?? http.Client(),
        _storage = storage ?? const FlutterSecureStorage();

  final http.Client _client;
  final FlutterSecureStorage _storage;
  static const _projectUrl = 'https://bowimjcgqkdaxnsbnuca.supabase.co';
  static const _publishableKey = 'sb_publishable_JOsDvoTixDLOiUqsMklZ2Q_naNtShjE';
  static const _accessKey = 'supabase_staff_access_token';
  static const _refreshKey = 'supabase_staff_refresh_token';
  static const _emailDomain = '@staff.detectiveconan.app';

  bool get isConfigured => _publishableKey.isNotEmpty;
  Uri _uri(String path) => Uri.parse('$_projectUrl$path');

  Map<String, String> _headers({String? token}) => {
        'content-type': 'application/json',
        'apikey': _publishableKey,
        if (token != null && token.isNotEmpty) 'authorization': 'Bearer $token',
      };

  Map<String, dynamic> _decode(http.Response response) {
    try {
      final decoded = jsonDecode(response.body);
      return decoded is Map<String, dynamic> ? decoded : <String, dynamic>{};
    } catch (_) {
      return <String, dynamic>{};
    }
  }

  String _message(Map<String, dynamic> data, int status) {
    final code = (data['error'] ?? data['msg'] ?? data['message'] ?? data['status'])?.toString();
    return switch (code) {
      'invalid_shared_password' => 'كلمة مرور الفريق المشتركة غير صحيحة.',
      'username_unavailable' => 'اسم المستخدم مستخدم بالفعل.',
      'invalid_credentials' || 'invalid_grant' => 'اسم المستخدم أو كلمة المرور غير صحيحة.',
      'staff_inactive' || 'pending' => 'طلبك قيد المراجعة. انتظر موافقة الإدارة قبل تسجيل الدخول.',
      'rejected' => 'تم رفض طلب الانضمام. تواصل مع إدارة التطبيق.',
      'request_not_pending' => 'الطلب لم يعد معلّقًا.',
      'administrator_exists' => 'يوجد مدير بالفعل؛ لا يمكن تعيين مدير ثانٍ.',
      'forbidden' => 'ليس لديك صلاحية لتنفيذ هذا الإجراء.',
      'unauthorized' => 'انتهت جلسة الإدارة. سجّل الدخول مجددًا.',
      'invalid_role' => 'الدور المحدد غير صالح.',
      _ => status == 401
          ? 'بيانات الدخول غير صحيحة.'
          : 'تعذر إتمام الطلب. (${code ?? status.toString()})',
    };
  }

  Future<Map<String, dynamic>> _post(String path, Map<String, dynamic> body,
      {String? token}) async {
    if (!isConfigured) {
      throw const SupabaseStaffApiException(
        'مفتاح Supabase غير مضاف إلى إعدادات بناء التطبيق.',
      );
    }
    final response = await _client
        .post(_uri(path), headers: _headers(token: token), body: jsonEncode(body))
        .timeout(const Duration(seconds: 20));
    final data = _decode(response);
    if (response.statusCode < 200 || response.statusCode >= 300) {
      throw SupabaseStaffApiException(_message(data, response.statusCode),
          statusCode: response.statusCode);
    }
    return data;
  }

  Future<String?> _token() => _storage.read(key: _accessKey);

  Future<bool> _refresh() async {
    final refreshToken = await _storage.read(key: _refreshKey);
    if (refreshToken == null || refreshToken.isEmpty || !isConfigured) return false;
    try {
      final response = await _client.post(
        _uri('/auth/v1/token?grant_type=refresh_token'),
        headers: _headers(),
        body: jsonEncode({'refresh_token': refreshToken}),
      ).timeout(const Duration(seconds: 20));
      if (response.statusCode != 200) return false;
      final data = _decode(response);
      final access = data['access_token'];
      final refresh = data['refresh_token'];
      if (access is! String || refresh is! String) return false;
      await _storage.write(key: _accessKey, value: access);
      await _storage.write(key: _refreshKey, value: refresh);
      return true;
    } catch (_) {
      return false;
    }
  }

  Future<Map<String, dynamic>> _invoke(String action,
      {Map<String, dynamic> body = const {}, bool authenticated = true}) async {
    var token = authenticated ? await _token() : null;
    if (authenticated && (token == null || token.isEmpty)) {
      throw const SupabaseStaffApiException('سجّل دخول الإدارة أولًا.');
    }
    try {
      return await _post('/functions/v1/staff-access',
          {'action': action, ...body}, token: token);
    } on SupabaseStaffApiException catch (error) {
      if (error.statusCode != 401 || !authenticated || !await _refresh()) rethrow;
      token = await _token();
      return _post('/functions/v1/staff-access',
          {'action': action, ...body}, token: token);
    }
  }

  Future<void> submitStaffRequest({
    required String username,
    required String password,
    required String sharedPassword,
  }) async {
    await _invoke('request', authenticated: false, body: {
      'username': username.trim(),
      'password': password,
      'shared_password': sharedPassword,
    });
  }

  Future<Map<String, dynamic>> login({
    required String username,
    required String password,
  }) async {
    final clean = username.trim().toLowerCase();
    final response = await _client.post(
      _uri('/auth/v1/token?grant_type=password'),
      headers: _headers(),
      body: jsonEncode({'email': '$clean$_emailDomain', 'password': password}),
    ).timeout(const Duration(seconds: 20));
    final data = _decode(response);
    if (response.statusCode != 200) {
      throw SupabaseStaffApiException(_message(data, response.statusCode),
          statusCode: response.statusCode);
    }
    final access = data['access_token'];
    final refresh = data['refresh_token'];
    if (access is! String || refresh is! String) {
      throw const SupabaseStaffApiException('تعذر إنشاء جلسة الإدارة.');
    }
    await _storage.write(key: _accessKey, value: access);
    await _storage.write(key: _refreshKey, value: refresh);
    try {
      final result = await _invoke('me');
      final user = result['user'];
      if (user is! Map) throw const SupabaseStaffApiException('بيانات الحساب غير مكتملة.');
      return Map<String, dynamic>.from(user);
    } catch (_) {
      await logout();
      rethrow;
    }
  }

  Future<Map<String, dynamic>> me() => _invoke('me');

  Future<void> registerStorageChannel({
    required String chatId,
    required String channelTitle,
  }) async {
    final token = await _token();
    if (token == null || token.isEmpty) {
      throw const SupabaseStaffApiException('سجّل دخول المالك أولًا.');
    }
    final response = await _client.post(
      _uri('/functions/v1/storage-channel'),
      headers: _headers(token: token),
      body: jsonEncode({
        'chat_id': chatId,
        'channel_title': channelTitle,
      }),
    ).timeout(const Duration(seconds: 20));
    final data = _decode(response);
    if (response.statusCode < 200 || response.statusCode >= 300) {
      throw SupabaseStaffApiException(_message(data, response.statusCode),
          statusCode: response.statusCode);
    }
  }

  Future<void> logout() async {
    final token = await _token();
    if (token != null && isConfigured) {
      try {
        await _client.post(_uri('/auth/v1/logout'),
            headers: _headers(token: token)).timeout(const Duration(seconds: 8));
      } catch (_) {}
    }
    await _storage.delete(key: _accessKey);
    await _storage.delete(key: _refreshKey);
  }

  Future<List<Map<String, dynamic>>> pendingRequests() async {
    final items = (await _invoke('pending_requests'))['items'];
    if (items is! List) return const [];
    return items.whereType<Map>()
        .map((item) => Map<String, dynamic>.from(item)).toList(growable: false);
  }

  Future<void> decideRequest({
    required String id,
    required bool approve,
    String role = 'viewer',
  }) async {
    await _invoke('decide_request',
        body: {'id': id, 'approve': approve, 'role': role});
  }

  Future<List<Map<String, dynamic>>> staff() async {
    final items = (await _invoke('staff'))['items'];
    if (items is! List) return const [];
    return items.whereType<Map>()
        .map((item) => Map<String, dynamic>.from(item)).toList(growable: false);
  }

  Future<void> updateStaff({required String id, required bool active}) async {
    await _invoke('update_staff', body: {'id': id, 'active': active});
  }
}
