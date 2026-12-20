class EpisodeMediaLink {
  const EpisodeMediaLink({
    required this.quality,
    required this.uri,
    this.label,
  });

  final String quality;
  final Uri uri;
  final String? label;

  factory EpisodeMediaLink.fromJson(Map<String, dynamic> json) {
    return EpisodeMediaLink(
      quality: (json['quality'] as String?)?.trim().isNotEmpty == true
          ? (json['quality'] as String).trim()
          : 'غير محدد',
      // Invalid/missing URLs become an empty URI and are rejected by the route resolver.
      uri: Uri.tryParse((json['url'] as String?)?.trim() ?? '') ?? Uri(),
      label: (json['label'] as String?)?.trim(),
    );
  }
}

class Episode {
  const Episode({
    required this.number,
    required this.title,
    this.season,
    this.synopsis,
    this.legacyLinks = const [],
    this.videoSources = const [],
  });

  final int number;
  final String title;
  final int? season;
  final String? synopsis;
  final List<EpisodeMediaLink> legacyLinks;
  final List<EpisodeMediaLink> videoSources;
}
