import '../models/episode.dart';

enum EpisodeRouteKind { telegram, inAppVideo, unavailable }

class EpisodeRoute {
  const EpisodeRoute({
    required this.kind,
    this.options = const [],
    this.message,
  });

  final EpisodeRouteKind kind;
  final List<EpisodeMediaLink> options;
  final String? message;
}

/// Resolves episode destinations using an admin-supplied cutoff.
/// The 1122 default is only a bootstrap value until remote admin settings load.
class EpisodeRouteResolver {
  const EpisodeRouteResolver({required this.legacyCutoff, this.legacyFallback});

  final int legacyCutoff;
  final Uri? legacyFallback;

  EpisodeRoute resolve(Episode episode) {
    if (episode.number <= legacyCutoff) {
      final validLinks = episode.legacyLinks
          .where((link) =>
              link.uri.scheme == 'https' &&
              link.uri.host == 't.me' &&
              link.uri.queryParameters.containsKey('start'))
          .toList(growable: false);

      if (validLinks.isEmpty) {
        final fallback = legacyFallback;
        if (fallback != null &&
            fallback.scheme == 'https' &&
            (fallback.host == 't.me' || fallback.host == 'telegram.me') &&
            fallback.userInfo.isEmpty) {
          return EpisodeRoute(
            kind: EpisodeRouteKind.telegram,
            options: [EpisodeMediaLink(quality: 'فتح البوت', uri: fallback)],
            message: 'رابط الحلقة غير متاح؛ يمكنك فتح البوت كخيار احتياطي.',
          );
        }
        return const EpisodeRoute(
          kind: EpisodeRouteKind.unavailable,
          message: 'روابط هذه الحلقة غير متاحة حاليًا.',
        );
      }
      return EpisodeRoute(
        kind: EpisodeRouteKind.telegram,
        options: validLinks,
      );
    }

    final validSources = episode.videoSources
        .where((link) =>
            link.uri.scheme == 'https' || link.uri.scheme == 'http')
        .toList(growable: false);

    if (validSources.isEmpty) {
      return const EpisodeRoute(
        kind: EpisodeRouteKind.unavailable,
        message: 'لم تتم إضافة مصدر مشاهدة لهذه الحلقة بعد.',
      );
    }

    return EpisodeRoute(
      kind: EpisodeRouteKind.inAppVideo,
      options: validSources,
    );
  }
}
