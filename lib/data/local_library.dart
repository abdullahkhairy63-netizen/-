import 'dart:convert';

import 'package:shared_preferences/shared_preferences.dart';

class WatchRecord {
  const WatchRecord({
    required this.contentId,
    required this.title,
    required this.positionMs,
    required this.durationMs,
    required this.updatedAt,
  });

  final String contentId;
  final String title;
  final int positionMs;
  final int durationMs;
  final DateTime updatedAt;

  double get progress => durationMs <= 0
      ? 0
      : (positionMs / durationMs).clamp(0.0, 1.0).toDouble();

  Map<String, Object> toMap() => {
        'contentId': contentId,
        'title': title,
        'positionMs': positionMs,
        'durationMs': durationMs,
        'updatedAt': updatedAt.toIso8601String(),
      };

  factory WatchRecord.fromMap(Map<String, dynamic> map) => WatchRecord(
        contentId: map['contentId'] as String,
        title: map['title'] as String? ?? '',
        positionMs: (map['positionMs'] as num?)?.toInt() ?? 0,
        durationMs: (map['durationMs'] as num?)?.toInt() ?? 0,
        updatedAt: DateTime.tryParse(map['updatedAt'] as String? ?? '') ??
            DateTime.fromMillisecondsSinceEpoch(0),
      );
}

/// Private on-device favorites, bookmarks and watch progress.
/// No account identifiers or media credentials are stored here.
class LocalLibrary {
  LocalLibrary(this._preferences);

  final SharedPreferences _preferences;

  static const _favoritesKey = 'local_library_favorites_v1';
  static const _historyKey = 'local_library_history_v1';
  static const _historyLimit = 100;

  Set<String> get favoriteIds =>
      (_preferences.getStringList(_favoritesKey) ?? const <String>[]).toSet();

  bool isFavorite(String contentId) => favoriteIds.contains(contentId);

  Future<void> setFavorite(String contentId, bool favorite) async {
    final id = contentId.trim();
    if (id.isEmpty || id.length > 160) {
      throw ArgumentError.value(contentId, 'contentId', 'Invalid content ID');
    }
    final values = favoriteIds;
    if (favorite) {
      values.add(id);
    } else {
      values.remove(id);
    }
    await _preferences.setStringList(_favoritesKey, values.toList()..sort());
  }

  List<WatchRecord> get watchHistory {
    final raw = _preferences.getString(_historyKey);
    if (raw == null || raw.isEmpty) return const [];
    try {
      final decoded = jsonDecode(raw);
      if (decoded is! List) return const [];
      return decoded
          .whereType<Map<String, dynamic>>()
          .map(WatchRecord.fromMap)
          .toList(growable: false);
    } on FormatException {
      return const [];
    } on TypeError {
      return const [];
    }
  }

  Future<void> saveProgress({
    required String contentId,
    required String title,
    required int positionMs,
    required int durationMs,
    DateTime? updatedAt,
  }) async {
    final id = contentId.trim();
    if (id.isEmpty || id.length > 160) {
      throw ArgumentError.value(contentId, 'contentId', 'Invalid content ID');
    }
    if (positionMs < 0 || durationMs < 0 || title.length > 240) {
      throw ArgumentError('Invalid watch progress values');
    }

    final updated = WatchRecord(
      contentId: id,
      title: title,
      positionMs: positionMs,
      durationMs: durationMs,
      updatedAt: updatedAt ?? DateTime.now(),
    );
    final records = watchHistory.where((item) => item.contentId != id).toList();
    records.insert(0, updated);
    final bounded = records.take(_historyLimit).map((item) => item.toMap()).toList();
    await _preferences.setString(_historyKey, jsonEncode(bounded));
  }

  Future<void> clearHistory() => _preferences.remove(_historyKey);

  Future<void> clearAll() async {
    await _preferences.remove(_favoritesKey);
    await _preferences.remove(_historyKey);
  }
}
