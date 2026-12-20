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
    // Reference content is loaded asynchronously from bundled JSON. Wait for
    // the target to enter the tree before asking Flutter to reveal it.
    for (var attempt = 0; attempt < 20 && finder.evaluate().isEmpty; attempt++) {
      await tester.pump(const Duration(milliseconds: 250));
    }
    expect(finder, findsWidgets);
    // ensureVisible locates the actual scrollable ancestor of the target.
    // This avoids assuming the first Scrollable belongs to the active page.
    await tester.ensureVisible(finder);
    await tester.pump(const Duration(milliseconds: 300));
  }

  Future<void> openSection(WidgetTester tester, String title) async {
    await tester.pumpWidget(const LittleDetectiveApp());
    await settlePage(tester);
    final target = find.text(title).first;
    await scrollTo(tester, target);
    await tester.tap(target);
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

    final episode = find.text('جريمة في قطار الموت');
    await scrollTo(tester, episode);
    await tester.tap(episode);
    await settlePage(tester);

    expect(find.text('360p'), findsOneWidget);
    expect(find.text('1080p'), findsOneWidget);
    expect(find.text('فتح عبر Telegram'), findsNWidgets(2));
  });

  testWidgets('search finds imported characters by English name',
      (tester) async {
    await tester.pumpWidget(const LittleDetectiveApp());
    await settlePage(tester);

    final searchTile = find.text('البحث').first;
    await scrollTo(tester, searchTile);
    await tester.tap(searchTile);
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

    final favorite = find.byTooltip('إضافة للمفضلة').first;
    await scrollTo(tester, favorite);
    await tester.tap(favorite);
    await tester.pump(const Duration(milliseconds: 250));

    await tester.tap(find.byTooltip('رجوع'));
    await settlePage(tester);
    await tester.tap(find.text('المفضلة').last);
    await settlePage(tester);

    expect(find.text('جريمة في قطار الموت'), findsOneWidget);
  });
}
