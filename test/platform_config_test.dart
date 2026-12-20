import 'package:flutter_test/flutter_test.dart';
import 'package:the_little_detective/models/platform_config.dart';

void main() {
  group('PlatformConfig', () {
    test('uses bootstrap cutoff only when remote setting is absent', () {
      expect(
        PlatformConfig.fromMap(null).legacyEpisodeCutoff,
        1122,
      );
    });

    test('accepts an admin-configured cutoff', () {
      expect(
        PlatformConfig.fromMap({'legacyEpisodeCutoff': 1200})
            .legacyEpisodeCutoff,
        1200,
      );
    });

    test('rejects unsafe or non-Telegram fallback URLs', () {
      expect(
        PlatformConfig.fromMap({
          'legacyFallbackUrl': 'https://example.com/redirect',
        }).legacyFallbackUrl,
        isNull,
      );
      expect(
        PlatformConfig.fromMap({
          'legacyFallbackUrl': 'javascript:alert(1)',
        }).legacyFallbackUrl,
        isNull,
      );
    });

    test('accepts a Telegram fallback destination', () {
      expect(
        PlatformConfig.fromMap({
          'legacyFallbackUrl': 'https://t.me/ec4869bot',
        }).legacyFallbackUrl,
        'https://t.me/ec4869bot',
      );
    });
  });
}
