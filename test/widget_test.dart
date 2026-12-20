import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:shared_preferences/shared_preferences.dart';
import 'package:the_little_detective/main.dart';

void main() {
  setUp(() {
    SharedPreferences.setMockInitialValues({});
  });

  Future<void> settlePage(WidgetTester tester) async {
    // Let route transitions and the reference JSON FutureBuilder complete.
    // Avoid pumpAndSettle because image placeholders may animate forever.
    await tester.pump(const Duration(milliseconds: 250));
    await tester.pump(const Duration(milliseconds: 900));
  }

  Future<void> scrollTo(WidgetTester tester, Finder finder) async {
    final homeScroll = find.byKey(const ValueKey('home-scroll'));
    final catalogScroll = find.byKey(const ValueKey('catalog-scroll'));
    final scrollView = homeScroll.evaluate().isNotEmpty ? homeScroll : catalogScroll;
    if (scrollView.evaluate().isEmpty) {
      fail('Expected a keyed scroll view before looking for: $finder');
    }
    for (var attempt = 0; attempt < 24; attempt++) {
      if (finder.evaluate().isNotEmpty) {
        await tester.ensureVisible(finder.first);
        await tester.pump(const Duration(milliseconds: 250));
        return;
      }
      await tester.drag(scrollView, const Offset(0, -360));
      await tester.pump(const Duration(milliseconds: 250));
    }
    fail('Timed out waiting for widget after scrolling: $finder');
  }

  Future<void> openSection(WidgetTester tester, String title) async {
    await tester.pumpWidget(const LittleDetectiveApp());
    await settlePage(tester);
    final target = find.text(title);
    await scrollTo(tester, target);
    await tester.tap(target.first);
    await settlePage(tester);
  }

  testWidgets('home screen shows the app identity and primary sections',
      (tester) async {
    await tester.pumpWidget(const LittleDetectiveApp());
    await settlePage(tester);

    expect(find.text('المتحري الصغير'), findsOneWidget);
    expect(find.text('مرحبًا بك في عالم المتحري الصغير'), findsOneWidget);
    expect(find.text('الحلقات'), findsOneWidget);
    expect(find.text('الأفلام'), findsOneWidget);
    expect(find.text('آخر الأخبار'), findsOneWidget);
  });

  testWidgets('episodes section displays imported reference records',
      (tester) async {
    await openSection(tester, 'الحلقات');

    expect(find.text('جريمة في قطار الموت'), findsOneWidget);
    expect(find.textContaining('بيانات مرجعية محدودة'), findsOneWidget);
  });

  testWidgets('known legacy episode exposes only its confirmed Telegram qualities',
      (tester) async {
    await openSection(tester, 'الحلقات');

    expect(find.text('بيانات مرجعية محدودة'), findsOneWidget);
    // The first catalog ListTile is the first published episode. Using the
    // row avoids coupling this route test to a localized title string.
    final episodeRow = find.byType(ListTile);
    await scrollTo(tester, episodeRow);
    await tester.tap(episodeRow.first);
    await settlePage(tester);

    expect(find.text('360p'), findsOneWidget);
    expect(find.text('1080p'), findsOneWidget);
    expect(find.text('فتح عبر Telegram'), findsNWidgets(2));
  });

  testWidgets('search finds imported characters by English name',
      (tester) async {
    await tester.pumpWidget(const LittleDetectiveApp());
    await settlePage(tester);

    final searchTile = find.text('البحث');
    await scrollTo(tester, searchTile);
    await tester.tap(searchTile.first);
    await settlePage(tester);

    final field = find.byType(TextField);
    expect(field, findsOneWidget);
    await tester.enterText(field, 'Ai Haibara');
    await tester.pump(const Duration(milliseconds: 300));

    expect(find.text('آي هايبارا (شيهو ميانو)'), findsOneWidget);
  });

  testWidgets('favorites are stored locally and shown in favorites tab',
      (tester) async {
    await openSection(tester, 'الحلقات');

    final favorite = find.byTooltip('إضافة للمفضلة');
    await scrollTo(tester, favorite);
    await tester.tap(favorite.first);
    await tester.pump(const Duration(milliseconds: 250));

    await tester.tap(find.byTooltip('رجوع'));
    await settlePage(tester);
    await tester.tap(find.text('المفضلة').last);
    await settlePage(tester);

    expect(find.text('جريمة في قطار الموت'), findsOneWidget);
  });
}
