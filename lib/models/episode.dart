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
      quality: json['quality'] as String? ?? 'غير محدد',
      uri: Uri.parse(json['url'] as String),
      label: json['label'] as String?,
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
