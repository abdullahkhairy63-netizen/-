import '../data/platform_config_repository.dart';
import '../models/episode.dart';
import '../models/platform_config.dart';
import 'episode_route_resolver.dart';

/// Runtime routing facade. It always reads the latest trusted platform
/// configuration before resolving; callers may cache the config stream at the
/// presentation layer, but must not hardcode the legacy cutoff.
class EpisodeRoutingService {
  EpisodeRoutingService(this._configRepository);

  final PlatformConfigRepository _configRepository;

  Future<EpisodeRoute> resolve(Episode episode) async {
    final PlatformConfig config = await _configRepository.getCurrent();
    final fallback = config.legacyFallbackUrl == null
        ? null
        : Uri.tryParse(config.legacyFallbackUrl!);

    return EpisodeRouteResolver(
      legacyCutoff: config.legacyEpisodeCutoff,
      legacyFallback: fallback,
    ).resolve(episode);
  }

  Stream<PlatformConfig> watchConfig() => _configRepository.watch();
}
