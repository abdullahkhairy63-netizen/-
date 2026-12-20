import 'package:cloud_firestore/cloud_firestore.dart';

class MediaLink {
  const MediaLink({required this.quality, required this.url, this.label});

  final String quality;
  final String url;
  final String? label;

  factory MediaLink.fromMap(Map<String, dynamic> map) => MediaLink(
        quality: (map['quality'] as String?)?.trim().isNotEmpty == true
            ? (map['quality'] as String).trim()
            : 'غير محدد',
        url: (map['url'] as String?) ?? '',
        label: map['label'] as String?,
      );
}

class CatalogShow {
  const CatalogShow({
    required this.id,
    required this.title,
    this.description = '',
    this.coverImage = '',
    this.releaseYear,
    this.genres = const [],
    this.status = 'ongoing',
    this.imdbRating,
  });

  final String id;
  final String title;
  final String description;
  final String coverImage;
  final String? releaseYear;
  final List<String> genres;
  final String status;
  final String? imdbRating;

  factory CatalogShow.fromMap(String id, Map<String, dynamic> map) =>
      CatalogShow(
        id: id,
        title: (map['title'] as String?) ?? id,
        description: (map['description'] as String?) ?? '',
        coverImage: (map['coverImage'] as String?) ?? '',
        releaseYear: map['releaseYear'] as String?,
        genres: (map['genres'] as List<dynamic>? ?? const [])
            .whereType<String>()
            .toList(growable: false),
        status: (map['status'] as String?) ?? 'ongoing',
        imdbRating: map['imdbRating'] as String?,
      );
}

class CatalogNewsItem {
  const CatalogNewsItem({
    required this.id,
    required this.title,
    required this.content,
    required this.date,
    this.image,
  });

  final String id;
  final String title;
  final String content;
  final String date;
  final String? image;

  factory CatalogNewsItem.fromMap(String id, Map<String, dynamic> map) =>
      CatalogNewsItem(
        id: id,
        title: (map['title'] as String?) ?? '',
        content: (map['content'] as String?) ?? '',
        date: (map['date'] as String?) ?? '',
        image: map['image'] as String?,
      );
}

class ConanCharacter {
  const ConanCharacter({
    required this.id,
    required this.nameAr,
    required this.nameEn,
    this.aliasAr = '',
    this.aliasEn = '',
    this.roleAr = '',
    this.roleEn = '',
    this.bioAr = '',
    this.bioEn = '',
    this.portraitImage,
  });

  final String id;
  final String nameAr;
  final String nameEn;
  final String aliasAr;
  final String aliasEn;
  final String roleAr;
  final String roleEn;
  final String bioAr;
  final String bioEn;
  final String? portraitImage;

  factory ConanCharacter.fromMap(String id, Map<String, dynamic> map) =>
      ConanCharacter(
        id: id,
        nameAr: (map['nameAr'] as String?) ?? '',
        nameEn: (map['nameEn'] as String?) ?? '',
        aliasAr: (map['aliasAr'] as String?) ?? '',
        aliasEn: (map['aliasEn'] as String?) ?? '',
        roleAr: (map['roleAr'] as String?) ?? '',
        roleEn: (map['roleEn'] as String?) ?? '',
        bioAr: (map['bioAr'] as String?) ?? '',
        bioEn: (map['bioEn'] as String?) ?? '',
        portraitImage: map['portraitImage'] as String?,
      );
}

class TriviaQuestion {
  const TriviaQuestion({
    required this.id,
    required this.questionAr,
    required this.questionEn,
    required this.optionsAr,
    required this.optionsEn,
    required this.correctIndex,
    required this.difficulty,
    this.explanationAr,
    this.explanationEn,
    this.episodeId,
    this.isActive = true,
  });

  final String id;
  final String questionAr;
  final String questionEn;
  final List<String> optionsAr;
  final List<String> optionsEn;
  final int correctIndex;
  final String difficulty;
  final String? explanationAr;
  final String? explanationEn;
  final String? episodeId;
  final bool isActive;

  factory TriviaQuestion.fromMap(String id, Map<String, dynamic> map) =>
      TriviaQuestion(
        id: id,
        questionAr: (map['questionAr'] as String?) ?? '',
        questionEn: (map['questionEn'] as String?) ?? '',
        optionsAr: (map['optionsAr'] as List<dynamic>? ?? const [])
            .whereType<String>().toList(growable: false),
        optionsEn: (map['optionsEn'] as List<dynamic>? ?? const [])
            .whereType<String>().toList(growable: false),
        correctIndex: (map['correctIndex'] as num?)?.toInt() ?? -1,
        difficulty: (map['difficulty'] as String?) ?? 'medium',
        explanationAr: map['explanationAr'] as String?,
        explanationEn: map['explanationEn'] as String?,
        episodeId: map['episodeId'] as String?,
        isActive: map['isActive'] as bool? ?? true,
      );
}


/// A manga chapter catalog entry. Page/image URLs are admin-managed and may
/// point to the bot or to an in-app reader, according to the chapter route.
class CatalogMangaChapter {
  const CatalogMangaChapter({
    required this.id,
    required this.title,
    required this.orderIndex,
    this.volume,
    this.chapterNumber,
    this.routeMode = 'bot',
    this.botUrl,
    this.readerPages = const [],
    this.isPublished = false,
    this.publishedAt,
  });

  final String id;
  final String title;
  final int orderIndex;
  final int? volume;
  final int? chapterNumber;
  final String routeMode;
  final String? botUrl;
  final List<String> readerPages;
  final bool isPublished;
  final DateTime? publishedAt;

  factory CatalogMangaChapter.fromMap(
    String id,
    Map<String, dynamic> map,
  ) =>
      CatalogMangaChapter(
        id: id,
        title: (map['title'] as String?) ?? id,
        orderIndex: (map['orderIndex'] as num?)?.toInt() ?? 0,
        volume: (map['volume'] as num?)?.toInt(),
        chapterNumber: (map['chapterNumber'] as num?)?.toInt(),
        routeMode: (map['routeMode'] as String?) == 'app' ? 'app' : 'bot',
        botUrl: map['botUrl'] as String?,
        readerPages: (map['readerPages'] as List<dynamic>? ?? const [])
            .whereType<String>()
            .toList(growable: false),
        isPublished: map['isPublished'] == true,
        publishedAt: (map['publishedAt'] as Timestamp?)?.toDate(),
      );
}
