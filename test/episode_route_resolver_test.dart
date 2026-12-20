import 'package:flutter_test/flutter_test.dart';
import 'package:the_little_detective/models/episode.dart';
import 'package:the_little_detective/services/episode_route_resolver.dart';

void main() {
  group('EpisodeRouteResolver', () {
    test('uses admin-managed Telegram links at or below the cutoff', () {
      final episode = Episode(
        number: 1122,
        title: 'الحلقة 1122',
        legacyLinks: [
          EpisodeMediaLink(
            quality: '360p',
            uri: Uri.parse(
              'https://t.me/ec4869bot?start=8f1c433fa7138be87b18ce437885fabf',
            ),
          ),
        ],
      );

      final route = const EpisodeRouteResolver(legacyCutoff: 1122).resolve(episode);
      expect(route.kind, EpisodeRouteKind.telegram);
      expect(route.options.single.quality, '360p');
    });

    test('does not invent or guess a missing legacy token', () {
      final episode = const Episode(number: 3, title: 'الحلقة 3');
      final route = const EpisodeRouteResolver(legacyCutoff: 1122).resolve(episode);
      expect(route.kind, EpisodeRouteKind.unavailable);
      expect(route.options, isEmpty);
    });

    test('uses in-app sources above the configured cutoff', () {
      final episode = Episode(
        number: 1123,
        title: 'الحلقة 1123',
        videoSources: [
          EpisodeMediaLink(
            quality: '1080p',
            uri: Uri.parse('https://media.example.org/episode-1123.m3u8'),
          ),
        ],
      );

      final route = const EpisodeRouteResolver(legacyCutoff: 1122).resolve(episode);
      expect(route.kind, EpisodeRouteKind.inAppVideo);
      expect(route.options.single.quality, '1080p');
    });

    test('uses only an explicitly supplied Telegram fallback for a missing legacy link', () {
      final episode = const Episode(number: 10, title: 'الحلقة 10');
      final route = EpisodeRouteResolver(
        legacyCutoff: 1122,
        legacyFallback: Uri.parse('https://t.me/ec4869bot'),
      ).resolve(episode);
      expect(route.kind, EpisodeRouteKind.telegram);
      expect(route.options.single.quality, 'فتح البوت');
    });

    test('rejects a non-Telegram fallback', () {
      final episode = const Episode(number: 10, title: 'الحلقة 10');
      final route = EpisodeRouteResolver(
        legacyCutoff: 1122,
        legacyFallback: Uri.parse('https://example.org/'),
      ).resolve(episode);
      expect(route.kind, EpisodeRouteKind.unavailable);
    });

    test('cutoff is configurable and not embedded in resolver logic', () {
      final episode = Episode(
        number: 1123,
        title: 'الحلقة 1123',
        legacyLinks: [
          EpisodeMediaLink(
            quality: '720p',
            uri: Uri.parse('https://t.me/examplebot?start=admin-managed-token'),
          ),
        ],
      );

      final route = const EpisodeRouteResolver(legacyCutoff: 1123).resolve(episode);
      expect(route.kind, EpisodeRouteKind.telegram);
    });
  });
}
