import 'package:cloud_firestore/cloud_firestore.dart';
import 'package:firebase_auth/firebase_auth.dart';

class StaffRequestRepository {
  StaffRequestRepository({
    FirebaseAuth? auth,
    FirebaseFirestore? firestore,
  })  : _auth = auth ?? FirebaseAuth.instance,
        _db = firestore ?? FirebaseFirestore.instance;

  final FirebaseAuth _auth;
  final FirebaseFirestore _db;

  Future<String> submit({required String username}) async {
    final clean = username.trim();
    if (clean.length < 3 || clean.length > 24 ||
        !RegExp(r'^[a-zA-Z0-9_.-]+$').hasMatch(clean)) {
      throw const FormatException(
        'اسم المستخدم يجب أن يكون من 3 إلى 24 حرفًا إنجليزيًا أو رقمًا.',
      );
    }

    var user = _auth.currentUser;
    if (user == null) {
      final credential = await _auth.signInAnonymously();
      user = credential.user;
    }
    if (user == null) {
      throw StateError('تعذر إنشاء جلسة طلب آمنة.');
    }

    final request = _db.collection('staffRequests').doc(user.uid);
    final existing = await request.get();
    if (existing.exists && existing.data()?['status'] == 'approved') {
      return 'approved';
    }
    if (existing.exists && existing.data()?['status'] == 'pending') {
      await request.update({
        'username': clean,
        'usernameLower': clean.toLowerCase(),
        'updatedAt': FieldValue.serverTimestamp(),
      });
      return 'pending';
    }

    await request.set({
      'uid': user.uid,
      'username': clean,
      'usernameLower': clean.toLowerCase(),
      'status': 'pending',
      'createdAt': FieldValue.serverTimestamp(),
      'updatedAt': FieldValue.serverTimestamp(),
    });
    return 'pending';
  }

  Stream<List<StaffRequest>> watchPending() {
    return _db
        .collection('staffRequests')
        .where('status', isEqualTo: 'pending')
        .orderBy('createdAt')
        .limit(20)
        .snapshots()
        .map((snapshot) => snapshot.docs
            .map((doc) => StaffRequest.fromMap(doc.id, doc.data()))
            .toList(growable: false));
  }

  Future<void> decide({
    required StaffRequest request,
    required bool approve,
    required String role,
  }) async {
    final actor = _auth.currentUser;
    if (actor == null) throw StateError('يجب تسجيل دخول الإدارة أولًا.');
    const assignableRoles = {'administrator', 'editor', 'moderator', 'viewer'};
    if (approve && !assignableRoles.contains(role)) {
      throw ArgumentError.value(role, 'role', 'غير مسموح بهذا الدور.');
    }

    final requestRef = _db.collection('staffRequests').doc(request.uid);
    final staffRef = _db.collection('staff').doc(request.uid);
    final batch = _db.batch();
    batch.update(requestRef, {
      'status': approve ? 'approved' : 'rejected',
      'role': approve ? role : null,
      'approvedBy': actor.uid,
      'decidedAt': FieldValue.serverTimestamp(),
    });
    if (approve) {
      batch.set(staffRef, {
        'uid': request.uid,
        'username': request.username,
        'role': role,
        'active': true,
        'approvedBy': actor.uid,
        'createdAt': FieldValue.serverTimestamp(),
      });
    }
    await batch.commit();
  }
}

class StaffRequest {
  const StaffRequest({
    required this.uid,
    required this.username,
    required this.status,
  });

  final String uid;
  final String username;
  final String status;

  factory StaffRequest.fromMap(String uid, Map<String, dynamic> data) =>
      StaffRequest(
        uid: uid,
        username: (data['username'] as String?) ?? 'بدون اسم',
        status: (data['status'] as String?) ?? 'pending',
      );
}
