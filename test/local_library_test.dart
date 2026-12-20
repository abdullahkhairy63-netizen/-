import 'package:flutter_test/flutter_test.dart';
import 'package:shared_preferences/shared_preferences.dart';
import 'package:the_little_detective/data/local_library.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  late LocalLibrary library;

  setUp(() async {
    SharedPreferences.setMockInitialValues({});
    library = LocalLibrary(await SharedPreferences.getInstance());
  });

  test('adds and removes favorites without duplicates', () async {
    await library.setFavorite('episode-1', true);
    await library.setFavorite('episode-1', true);
    expect(library.favoriteIds, {'episode-1'});

    await library.setFavorite('episode-1', false);
    expect(library.favoriteIds, isEmpty);
  });

  test('stores watch progress and moves updated items to the top', () async {
    final firstTime = DateTime.utc(2026, 1, 1);
    final secondTime = DateTime.utc(2026, 1, 2);

    await library.saveProgress(
      contentId: 'episode-1',
      title: 'الحلقة الأولى',
      positionMs: 1000,
      durationMs: 10000,
      updatedAt: firstTime,
    );
    await library.saveProgress(
      contentId: 'episode-2',
      title: 'الحلقة الثانية',
      positionMs: 5000,
      durationMs: 10000,
      updatedAt: secondTime,
    );
    await library.saveProgress(
      contentId: 'episode-1',
      title: 'الحلقة الأولى',
      positionMs: 9000,
      durationMs: 10000,
      updatedAt: secondTime,
    );

    expect(library.watchHistory, hasLength(2));
    expect(library.watchHistory.first.contentId, 'episode-1');
    expect(library.watchHistory.first.progress, 0.9);
  });

  test('rejects invalid IDs and negative progress', () async {
    expect(
      library.setFavorite(' ', true),
      throwsA(isA<ArgumentError>()),
    );
    expect(
      library.saveProgress(
        contentId: 'episode-1',
        title: 'الحلقة',
        positionMs: -1,
        durationMs: 100,
      ),
      throwsA(isA<ArgumentError>()),
    );
  });

  test('clear history does not clear favorites', () async {
    await library.setFavorite('movie-1', true);
    await library.saveProgress(
      contentId: 'episode-1',
      title: 'الحلقة',
      positionMs: 1,
      durationMs: 2,
    );

    await library.clearHistory();
    expect(library.watchHistory, isEmpty);
    expect(library.isFavorite('movie-1'), isTrue);
  });
}
