import 'package:cloud_firestore/cloud_firestore.dart';

import '../models/catalog_models.dart';
import '../models/episode.dart';
import 'catalog_page.dart';

abstract interface class CatalogRepository {
  Future<CatalogPage<CatalogShow, DocumentSnapshot<Map<String, dynamic>>>>
      getShowsPage({DocumentSnapshot<Map<String, dynamic>>? after});

  Future<CatalogPage<Episode, DocumentSnapshot<Map<String, dynamic>>>>
      getEpisodesPage({
    required String showId,
    DocumentSnapshot<Map<String, dynamic>>? after,
  });

  Future<CatalogPage<CatalogNewsItem, DocumentSnapshot<Map<String, dynamic>>>>
      getNewsPage({DocumentSnapshot<Map<String, dynamic>>? after});

  /// Live first-page feeds. Older content is fetched with the paginated methods.
  Stream<List<Episode>> watchPublishedEpisodes({required String showId});
  Stream<List<CatalogNewsItem>> watchPublishedNews();
  Stream<List<CatalogMangaChapter>> watchPublishedManga();
}

class FirestoreCatalogRepository implements CatalogRepository {
  FirestoreCatalogRepository(this._db);

  final FirebaseFirestore _db;
  static const int pageSize = 20;

  @override
  Future<CatalogPage<CatalogShow, DocumentSnapshot<Map<String, dynamic>>>>
      getShowsPage({DocumentSnapshot<Map<String, dynamic>>? after}) async {
    Query<Map<String, dynamic>> query = _db
        .collection('catalogShows')
        .where('isPublished', isEqualTo: true)
        .orderBy('title')
        .limit(pageSize);
    if (after != null) query = query.startAfterDocument(after);
    final snapshot = await query.get();
    return CatalogPage(
      items: snapshot.docs
          .map((doc) => CatalogShow.fromMap(doc.id, doc.data()))
          .toList(growable: false),
      nextCursor: snapshot.docs.isEmpty ? null : snapshot.docs.last,
      hasMore: snapshot.docs.length == pageSize,
    );
  }

  Episode _episodeFromDocument(
    QueryDocumentSnapshot<Map<String, dynamic>> doc,
  ) {
    final data = doc.data();
    return Episode(
      number: (data['episodeNumber'] as num?)?.toInt() ?? 0,
      title: (data['title'] as String?) ?? doc.id,
      season: (data['seasonNumber'] as num?)?.toInt(),
      synopsis: data['description'] as String?,
      legacyLinks: (data['watchLinks'] as List<dynamic>? ?? const [])
          .whereType<Map<String, dynamic>>()
          .map(EpisodeMediaLink.fromJson)
          .toList(growable: false),
      videoSources: (data['videoSources'] as List<dynamic>? ?? const [])
          .whereType<Map<String, dynamic>>()
          .map(EpisodeMediaLink.fromJson)
          .toList(growable: false),
    );
  }

  @override
  Future<CatalogPage<Episode, DocumentSnapshot<Map<String, dynamic>>>>
      getEpisodesPage({
    required String showId,
    DocumentSnapshot<Map<String, dynamic>>? after,
  }) async {
    Query<Map<String, dynamic>> query = _db
        .collection('catalogShows')
        .doc(showId)
        .collection('episodes')
        .where('isPublished', isEqualTo: true)
        .orderBy('orderIndex')
        .limit(pageSize);
    if (after != null) query = query.startAfterDocument(after);
    final snapshot = await query.get();
    return CatalogPage(
      items: snapshot.docs.map(_episodeFromDocument).toList(growable: false),
      nextCursor: snapshot.docs.isEmpty ? null : snapshot.docs.last,
      hasMore: snapshot.docs.length == pageSize,
    );
  }

  @override
  Future<CatalogPage<CatalogNewsItem, DocumentSnapshot<Map<String, dynamic>>>>
      getNewsPage({DocumentSnapshot<Map<String, dynamic>>? after}) async {
    Query<Map<String, dynamic>> query = _db
        .collection('news')
        .where('isPublished', isEqualTo: true)
        .orderBy('date', descending: true)
        .limit(pageSize);
    if (after != null) query = query.startAfterDocument(after);
    final snapshot = await query.get();
    return CatalogPage(
      items: snapshot.docs
          .map((doc) => CatalogNewsItem.fromMap(doc.id, doc.data()))
          .toList(growable: false),
      nextCursor: snapshot.docs.isEmpty ? null : snapshot.docs.last,
      hasMore: snapshot.docs.length == pageSize,
    );
  }

  @override
  Stream<List<Episode>> watchPublishedEpisodes({required String showId}) {
    return _db
        .collection('catalogShows')
        .doc(showId)
        .collection('episodes')
        .where('isPublished', isEqualTo: true)
        .orderBy('orderIndex')
        .limit(pageSize)
        .snapshots()
        .map((snapshot) => snapshot.docs
            .map(_episodeFromDocument)
            .toList(growable: false));
  }

  @override
  Stream<List<CatalogNewsItem>> watchPublishedNews() {
    return _db
        .collection('news')
        .where('isPublished', isEqualTo: true)
        .orderBy('date', descending: true)
        .limit(pageSize)
        .snapshots()
        .map((snapshot) => snapshot.docs
            .map((doc) => CatalogNewsItem.fromMap(doc.id, doc.data()))
            .toList(growable: false));
  }

  @override
  Stream<List<CatalogMangaChapter>> watchPublishedManga() {
    return _db
        .collection('mangaChapters')
        .where('isPublished', isEqualTo: true)
        .orderBy('orderIndex')
        .limit(pageSize)
        .snapshots()
        .map((snapshot) => snapshot.docs
            .map((doc) => CatalogMangaChapter.fromMap(doc.id, doc.data()))
            .toList(growable: false));
  }
}
