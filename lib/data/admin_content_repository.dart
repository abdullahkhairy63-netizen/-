import 'package:cloud_firestore/cloud_firestore.dart';

class AdminContentRepository {
  AdminContentRepository({FirebaseFirestore? firestore})
      : _db = firestore ?? FirebaseFirestore.instance;

  final FirebaseFirestore _db;

  static const _maxText = 12000;

  Future<String> publishNews({
    required String title,
    required String content,
    String? imageUrl,
    String? videoUrl,
    bool publish = true,
  }) async {
    final cleanTitle = title.trim();
    final cleanContent = content.trim();
    if (cleanTitle.isEmpty || cleanTitle.length > 180) {
      throw const FormatException('عنوان المنشور مطلوب وبحد أقصى 180 حرفًا.');
    }
    if (cleanContent.isEmpty || cleanContent.length > _maxText) {
      throw const FormatException('محتوى المنشور مطلوب وبحد أقصى 12000 حرف.');
    }
    _validateOptionalUrl(imageUrl);
    _validateOptionalUrl(videoUrl);

    final ref = _db.collection('news').doc();
    final batch = _db.batch();
    batch.set(ref, {
      'title': cleanTitle,
      'content': cleanContent,
      if (imageUrl?.trim().isNotEmpty == true) 'image': imageUrl!.trim(),
      if (videoUrl?.trim().isNotEmpty == true) 'videoUrl': videoUrl!.trim(),
      'date': DateTime.now().toUtc().toIso8601String(),
      'isPublished': publish,
      'createdAt': FieldValue.serverTimestamp(),
      'updatedAt': FieldValue.serverTimestamp(),
    });
    if (publish) {
      final notice = _db.collection('notifications').doc();
      batch.set(notice, {
        'type': 'news',
        'title': cleanTitle,
        'body': cleanContent.length > 140
            ? '${cleanContent.substring(0, 140)}…'
            : cleanContent,
        'targetId': ref.id,
        'targetCollection': 'news',
        'isPublished': true,
        'createdAt': FieldValue.serverTimestamp(),
      });
    }
    await batch.commit();
    return ref.id;
  }

  Future<String> publishEpisode({
    required String showId,
    required int episodeNumber,
    required String title,
    required int orderIndex,
    required List<Map<String, String>> watchLinks,
    required List<Map<String, String>> videoSources,
    String? description,
    int? seasonNumber,
    bool publish = true,
  }) async {
    if (showId.trim().isEmpty) throw const FormatException('يجب تحديد العمل.');
    if (episodeNumber < 1 || orderIndex < 0) {
      throw const FormatException('رقم الحلقة وترتيبها غير صالحين.');
    }
    final cleanTitle = title.trim();
    if (cleanTitle.isEmpty || cleanTitle.length > 180) {
      throw const FormatException('عنوان الحلقة مطلوب وبحد أقصى 180 حرفًا.');
    }
    _validateLinks(watchLinks, telegramOnly: true);
    _validateLinks(videoSources, telegramOnly: false);

    final ref = _db
        .collection('catalogShows')
        .doc(showId)
        .collection('episodes')
        .doc('episode_${episodeNumber.toString().padLeft(4, '0')}');
    final batch = _db.batch();
    batch.set(ref, {
      'episodeNumber': episodeNumber,
      'title': cleanTitle,
      'orderIndex': orderIndex,
      if (description?.trim().isNotEmpty == true)
        'description': description!.trim(),
      if (seasonNumber != null) 'seasonNumber': seasonNumber,
      'watchLinks': watchLinks,
      'videoSources': videoSources,
      'isPublished': publish,
      'publishedAt': publish ? FieldValue.serverTimestamp() : null,
      'createdAt': FieldValue.serverTimestamp(),
      'updatedAt': FieldValue.serverTimestamp(),
    }, SetOptions(merge: true));

    if (publish) {
      final notice = _db.collection('notifications').doc();
      batch.set(notice, {
        'type': 'episode',
        'title': 'حلقة جديدة: $cleanTitle',
        'body': 'الحلقة رقم $episodeNumber أصبحت متاحة الآن.',
        'targetId': ref.id,
        'targetCollection': 'catalogShows/$showId/episodes',
        'isPublished': true,
        'createdAt': FieldValue.serverTimestamp(),
      });
    }
    await batch.commit();
    return ref.id;
  }

  Future<void> setNewsPublished(String id, bool published) async {
    await _db.collection('news').doc(id).update({
      'isPublished': published,
      'updatedAt': FieldValue.serverTimestamp(),
      if (published) 'date': DateTime.now().toUtc().toIso8601String(),
    });
  }

  Future<void> deleteNews(String id) async {
    await _db.collection('news').doc(id).delete();
  }

  Stream<List<Map<String, dynamic>>> watchPublishedNotifications() {
    return _db
        .collection('notifications')
        .where('isPublished', isEqualTo: true)
        .orderBy('createdAt', descending: true)
        .limit(20)
        .snapshots()
        .map((snapshot) => snapshot.docs
            .map((doc) => {'id': doc.id, ...doc.data()})
            .toList(growable: false));
  }

  void _validateLinks(
    List<Map<String, String>> links, {
    required bool telegramOnly,
  }) {
    if (links.length > 8) {
      throw const FormatException('الحد الأقصى 8 روابط لكل نوع.');
    }
    for (final link in links) {
      final url = link['url']?.trim() ?? '';
      final quality = link['quality']?.trim() ?? '';
      final uri = Uri.tryParse(url);
      if (quality.isEmpty || uri == null ||
          (uri.scheme != 'https' && (telegramOnly || uri.scheme != 'http')) ||
          uri.userInfo.isNotEmpty) {
        throw const FormatException('يوجد رابط أو جودة غير صالحة.');
      }
      if (telegramOnly &&
          (uri.host != 't.me' || !uri.queryParameters.containsKey('start'))) {
        throw const FormatException('روابط الحلقات القديمة يجب أن تكون روابط بوت Telegram صحيحة.');
      }
    }
  }

  void _validateOptionalUrl(String? value) {
    if (value == null || value.trim().isEmpty) return;
    final uri = Uri.tryParse(value.trim());
    if (uri == null ||
        (uri.scheme != 'https' && uri.scheme != 'http') ||
        uri.host.isEmpty ||
        uri.userInfo.isNotEmpty) {
      throw const FormatException('رابط الوسائط غير صالح.');
    }
  }
}
