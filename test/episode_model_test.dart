import 'package:flutter_test/flutter_test.dart';
import 'package:the_little_detective/models/episode.dart';

void main() {
  group('EpisodeMediaLink.fromJson', () {
    test('parses a valid quality link', () {
      final link = EpisodeMediaLink.fromJson({
        'quality': ' 1080p ',
        'url': 'https://t.me/examplebot?start=opaque',
      });
      expect(link.quality, '1080p');
      expect(link.uri.host, 't.me');
    });

    test('handles missing or malformed values without throwing', () {
      final missing = EpisodeMediaLink.fromJson({});
      final malformed = EpisodeMediaLink.fromJson({
        'quality': ' ',
        'url': 'http://[invalid',
      });
      expect(missing.quality, 'غير محدد');
      expect(missing.uri.toString(), isEmpty);
      expect(malformed.quality, 'غير محدد');
      expect(malformed.uri.toString(), isEmpty);
    });
  });
}
