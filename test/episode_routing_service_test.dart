import 'package:flutter_test/flutter_test.dart';
import 'package:the_little_detective/data/platform_config_repository.dart';
import 'package:the_little_detective/models/episode.dart';
import 'package:the_little_detective/models/platform_config.dart';
import 'package:the_little_detective/services/episode_routing_service.dart';
import 'package:the_little_detective/services/episode_route_resolver.dart';

class _FakeConfigRepository implements PlatformConfigRepository {
  _FakeConfigRepository(this.config);
  final PlatformConfig config;

  @override
  Future<PlatformConfig> getCurrent() async => config;

  @override
  Stream<PlatformConfig> watch() => Stream.value(config);
}

void main() {
  test('uses the remotely configured cutoff at runtime', () async {
    final service = EpisodeRoutingService(
      _FakeConfigRepository(
        PlatformConfig.fromMap({'legacyEpisodeCutoff': 9}),
      ),
    );

    final route = await service.resolve(
      const Episode(number: 10, title: 'Episode 10'),
    );

    expect(route.kind, EpisodeRouteKind.unavailable);
  });

  test('uses admin configured Telegram fallback for old episodes', () async {
    final service = EpisodeRoutingService(
      _FakeConfigRepository(
        PlatformConfig.fromMap({
          'legacyEpisodeCutoff': 1122,
          'legacyFallbackUrl': 'https://t.me/ec4869bot',
        }),
      ),
    );

    final route = await service.resolve(
      const Episode(number: 1, title: 'Episode 1'),
    );

    expect(route.kind, EpisodeRouteKind.telegram);
    expect(route.options.single.uri.host, 't.me');
  });
}
