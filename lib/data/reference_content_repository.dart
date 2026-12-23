import 'dart:convert';

import 'package:flutter/services.dart';

class ReferenceContent {
  const ReferenceContent({
    required this.shows,
    required this.episodes,
    required this.movies,
    required this.characters,
    required this.trivia,
    required this.manga,
    required this.news,
  });

  final List<Map<String, dynamic>> shows;
  final List<Map<String, dynamic>> episodes;
  final List<Map<String, dynamic>> movies;
  final List<Map<String, dynamic>> characters;
  final List<Map<String, dynamic>> trivia;
  final List<Map<String, dynamic>> manga;
  final List<Map<String, dynamic>> news;

  factory ReferenceContent.fromMap(Map<String, dynamic> map) {
    List<Map<String, dynamic>> readList(String key) {
      final raw = map[key];
      if (raw is! List) return const [];
      return raw
          .whereType<Map>()
          .map((item) => Map<String, dynamic>.from(item))
          .toList(growable: false);
    }

    return ReferenceContent(
      shows: readList('shows'),
      episodes: readList('episodes'),
      movies: readList('movies'),
      characters: readList('characters'),
      trivia: readList('trivia'),
      manga: readList('manga'),
      news: readList('news'),
    );
  }
}

class ReferenceContentRepository {
  ReferenceContentRepository._();

  static Future<ReferenceContent>? _cached;

  static Future<ReferenceContent> load() {
    return _cached ??= _load();
  }

  static Future<ReferenceContent> _load() async {
    late final String raw;
    try {
      raw = await rootBundle.loadString('assets/data/reference_seed.json');
    } on FlutterError {
      // The approved starting catalog is empty; a missing optional reference
      // seed must render empty sections rather than break navigation/search.
      return ReferenceContent.fromMap(const <String, dynamic>{});
    }
    final decoded = jsonDecode(raw);
    if (decoded is! Map<String, dynamic>) {
      throw const FormatException('Invalid reference content catalog');
    }
    return ReferenceContent.fromMap(decoded);
  }
}
