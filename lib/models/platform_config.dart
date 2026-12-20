class PlatformConfig {
  const PlatformConfig({
    required this.legacyEpisodeCutoff,
    this.legacyFallbackUrl,
    this.maintenanceMode = false,
    this.catalogVersion = 0,
    this.updatedAt,
  });

  final int legacyEpisodeCutoff;
  final String? legacyFallbackUrl;
  final bool maintenanceMode;
  final int catalogVersion;
  final DateTime? updatedAt;

  factory PlatformConfig.fromMap(Map<String, dynamic>? map) {
    final data = map ?? const <String, dynamic>{};
    final rawCutoff = data['legacyEpisodeCutoff'];
    final cutoff = rawCutoff is num ? rawCutoff.toInt() : 1122;
    final fallback = _validatedTelegramUrl(data['legacyFallbackUrl']);
    final rawUpdatedAt = data['updatedAt'];

    return PlatformConfig(
      legacyEpisodeCutoff: cutoff < 1 ? 1122 : cutoff,
      legacyFallbackUrl: fallback,
      maintenanceMode: data['maintenanceMode'] == true,
      catalogVersion: data['catalogVersion'] is num
          ? (data['catalogVersion'] as num).toInt()
          : 0,
      updatedAt: rawUpdatedAt is DateTime ? rawUpdatedAt : null,
    );
  }

  static String? _validatedTelegramUrl(Object? value) {
    if (value is! String || value.length > 512) return null;
    final uri = Uri.tryParse(value);
    if (uri == null ||
        uri.scheme != 'https' ||
        (uri.host != 't.me' && uri.host != 'telegram.me') ||
        uri.userInfo.isNotEmpty) {
      return null;
    }
    return uri.toString();
  }
}
