/// Bootstrap defaults only. Trusted remote configuration must replace these
/// values after the app connects to the correct backend.
class AppDefaults {
  AppDefaults._();

  static const String appNameAr = 'المتحري الصغير';
  static const String appNameEn = 'The Little Detective';

  /// Temporary bootstrap value from the approved product scope.
  /// Never use this as the permanent source of truth; admins can change it.
  static const int bootstrapLegacyEpisodeCutoff = 1122;

  static const String legacyFallbackBotUrl = 'https://t.me/ec4869bot';
  static const String aboutDetectiveUrl = 'https://t.me/detective1196';
  static const String aboutDeveloperUrl = 'https://t.me/Dictator_EG';
}
