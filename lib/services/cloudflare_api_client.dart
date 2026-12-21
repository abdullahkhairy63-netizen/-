import 'dart:convert';

import 'package:flutter_secure_storage/flutter_secure_storage.dart';
import 'package:http/http.dart' as http;

class CloudflareApiException implements Exception {
  const CloudflareApiException(this.message, {this.statusCode});
  final String message;
  final int? statusCode;
  @override String toString() => message;
}

class CloudflareApiClient {
  CloudflareApiClient({http.Client? client, FlutterSecureStorage? storage, String? baseUrl})
      : _client = client ?? http.Client(),
        _storage = storage ?? const FlutterSecureStorage(),
        _baseUrl = (baseUrl ?? const String.fromEnvironment('API_BASE_URL')).trim();
  final http.Client _client;
  final FlutterSecureStorage _storage;
  final String _baseUrl;
  static const _tokenKey = 'cloudflare_staff_token';
  bool get isConfigured => _baseUrl.startsWith('https://');
  Uri _uri(String path) {
    if (!isConfigured) throw const CloudflareApiException('خادم Cloudflare لم يتم نشره وربطه بالتطبيق بعد.');
    return Uri.parse(_baseUrl + (path.startsWith('/') ? path : '/' + path));
  }
  Future<Map<String, dynamic>> _send(String method, String path, {Map<String, dynamic>? body, bool authenticated = false}) async {
    final headers = <String, String>{'content-type': 'application/json'};
    if (authenticated) {
      final token = await _storage.read(key: _tokenKey);
      if (token == null || token.isEmpty) throw const CloudflareApiException('سجّل دخول الإدارة أولًا.');
      headers['authorization'] = 'Bearer ' + token;
    }
    final uri = _uri(path);
    late http.Response response;
    try {
      if (method == 'GET') {
        response = await _client.get(uri, headers: headers).timeout(const Duration(seconds: 20));
      } else if (method == 'POST') {
        response = await _client.post(uri, headers: headers, body: jsonEncode(body ?? const {})).timeout(const Duration(seconds: 20));
      } else if (method == 'PATCH') {
        response = await _client.patch(uri, headers: headers, body: jsonEncode(body ?? const {})).timeout(const Duration(seconds: 20));
      } else { throw const CloudflareApiException('طريقة الطلب غير مدعومة.'); }
    } on CloudflareApiException { rethrow; } catch (_) {
      throw const CloudflareApiException('تعذر الاتصال بخادم Cloudflare. تحقق من الإنترنت وحاول مجددًا.');
    }
    Map<String, dynamic> data;
    try { final decoded = jsonDecode(response.body); data = decoded is Map<String, dynamic> ? decoded : <String, dynamic>{}; } catch (_) { data = <String, dynamic>{}; }
    if (response.statusCode < 200 || response.statusCode >= 300) {
      throw CloudflareApiException(_messageFor(data['error'] as String?), statusCode: response.statusCode);
    }
    return data;
  }
  String _messageFor(String? code) => switch (code) {
    'invalid_credentials' => 'اسم المستخدم أو كلمة المرور غير صحيحة.',
    'username_unavailable' => 'اسم المستخدم مستخدم بالفعل.',
    'invalid_shared_password' => 'كلمة مرور الفريق غير صحيحة.',
    'staff_requests_not_configured' => 'لم يضبط المالك كلمة مرور الفريق في Cloudflare بعد.',
    'request_already_pending' => 'يوجد طلب معلّق بنفس اسم المستخدم.',
    'too_many_attempts' => 'محاولات كثيرة. انتظر قليلًا ثم حاول مرة أخرى.',
    'unauthorized' => 'انتهت جلسة الإدارة. سجّل الدخول مجددًا.',
    'forbidden' => 'ليس لديك صلاحية لتنفيذ هذا الإجراء.',
    'request_not_pending' => 'الطلب لم يعد معلّقًا.',
    'invalid_role' => 'الدور المحدد غير صالح.',
    _ => 'تعذر إتمام الطلب (' + (code ?? 'unknown') + ').',
  };
  Future<Map<String, dynamic>> setupStatus() => _send('GET', '/v1/setup/status');
  Future<Map<String, dynamic>> setupOwner({
    required String bootstrapToken,
    required String username,
    required String password,
    required String telegramUserId,
    required String storageChatId,
    required String storageInviteLink,
  }) async {
    final uri = _uri('/v1/setup/owner');
    late http.Response response;
    try {
      response = await _client.post(uri,
        headers: {'content-type': 'application/json', 'x-bootstrap-token': bootstrapToken},
        body: jsonEncode({
          'username': username.trim(),
          'password': password,
          'telegram_user_id': telegramUserId.trim(),
          'storage_chat_id': storageChatId.trim(),
          'storage_invite_link': storageInviteLink.trim(),
        })).timeout(const Duration(seconds: 30));
    } catch (_) {
      throw const CloudflareApiException('تعذر الاتصال بخادم Cloudflare. تحقق من الإنترنت وحاول مجددًا.');
    }
    Map<String, dynamic> data;
    try { final decoded = jsonDecode(response.body); data = decoded is Map<String, dynamic> ? decoded : <String, dynamic>{}; }
    catch (_) { data = <String, dynamic>{}; }
    if (response.statusCode < 200 || response.statusCode >= 300) {
      throw CloudflareApiException(_messageFor(data['error'] as String?), statusCode: response.statusCode);
    }
    return data;
  }
  Future<Map<String, dynamic>> activateTelegramBot() =>
      _send('POST', '/v1/admin/telegram/webhook/register', authenticated: true);
  Future<void> submitStaffRequest({required String username, required String password}) async => _send('POST', '/v1/staff-requests', body: {'username': username.trim(), 'password': password});
  Future<Map<String, dynamic>> login({required String username, required String password}) async {
    final result = await _send('POST', '/v1/auth/login', body: {'username': username.trim(), 'password': password});
    final token = result['token'];
    if (token is! String || token.isEmpty) throw const CloudflareApiException('استجابة تسجيل الدخول غير مكتملة.');
    await _storage.write(key: _tokenKey, value: token);
    return Map<String, dynamic>.from(result['user'] as Map);
  }
  Future<void> logout() => _storage.delete(key: _tokenKey);
  Future<Map<String, dynamic>> me() => _send('GET', '/v1/auth/me', authenticated: true);
  Future<List<Map<String, dynamic>>> pendingRequests() async {
    final items = (await _send('GET', '/v1/admin/staff-requests', authenticated: true))['items'];
    if (items is! List) return const [];
    return items.whereType<Map>().map((item) => Map<String, dynamic>.from(item)).toList(growable: false);
  }
  Future<void> decideRequest({required String id, required bool approve, String role = 'viewer'}) async {
    await _send('POST', '/v1/admin/staff-requests/' + id + '/decision', authenticated: true, body: {'approve': approve, 'role': role});
  }
  Future<List<Map<String, dynamic>>> staff() async {
    final items = (await _send('GET', '/v1/admin/staff', authenticated: true))['items'];
    if (items is! List) return const [];
    return items.whereType<Map>().map((item) => Map<String, dynamic>.from(item)).toList(growable: false);
  }
  Future<void> updateStaff({required String id, bool? active, String? role}) async {
    await _send('PATCH', '/v1/admin/staff/' + id, authenticated: true, body: {if (active != null) 'active': active, if (role != null) 'role': role});
  }
}