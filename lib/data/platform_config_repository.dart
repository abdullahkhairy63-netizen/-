import 'package:cloud_firestore/cloud_firestore.dart';

import '../models/platform_config.dart';

abstract interface class PlatformConfigRepository {
  Future<PlatformConfig> getCurrent();
  Stream<PlatformConfig> watch();
}

class FirestorePlatformConfigRepository
    implements PlatformConfigRepository {
  FirestorePlatformConfigRepository(this._db);

  final FirebaseFirestore _db;

  DocumentReference<Map<String, dynamic>> get _document =>
      _db.collection('platformConfig').doc('public');

  @override
  Future<PlatformConfig> getCurrent() async {
    final snapshot = await _document.get();
    return PlatformConfig.fromMap(snapshot.data());
  }

  @override
  Stream<PlatformConfig> watch() => _document.snapshots().map(
        (snapshot) => PlatformConfig.fromMap(snapshot.data()),
      );
}
