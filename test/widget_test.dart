import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:shared_preferences/shared_preferences.dart';
import 'package:the_little_detective/main.dart';

void main() {
  setUp(() {
    SharedPreferences.setMockInitialValues({});
  });

  Future<void> openSection(WidgetTester tester, String title) async {
    await tester.pumpWidget(const LittleDetectiveApp());
    final target = find.text(title).first;
    await tester.ensureVisible(target);
    await tester.tap(target);
    // Avoid pumpAndSettle: cached-image placeholders may contain an
    // intentionally repeating progress animation.
    await tester.pump(const Duration(milliseconds: 600));
    await tester.pump();
  }

  testWidgets('home screen shows the app identity and primary sections',
      (tester) async {
    await tester.pumpWidget(const LittleDetectiveApp());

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

    await tester.tap(find.text('جريمة في قطار الموت'));
    await tester.pump(const Duration(milliseconds: 250));

    expect(find.text('360p'), findsOneWidget);
    expect(find.text('1080p'), findsOneWidget);
    expect(find.text('فتح عبر Telegram'), findsNWidgets(2));
  });

  testWidgets('search finds imported characters by English name',
      (tester) async {
    await tester.pumpWidget(const LittleDetectiveApp());
    final searchTile = find.text('البحث').first;
    await tester.ensureVisible(searchTile);
    await tester.tap(searchTile);
    await tester.pump(const Duration(milliseconds: 600));
    await tester.pump();

    final field = find.byType(TextField);
    expect(field, findsOneWidget);
    await tester.enterText(field, 'Ai Haibara');
    await tester.pump(const Duration(milliseconds: 250));

    expect(find.text('آي هايبارا (شيهو ميانو)'), findsOneWidget);
  });

  testWidgets('favorites are stored locally and shown in favorites tab',
      (tester) async {
    await openSection(tester, 'الحلقات');

    final favorite = find.byTooltip('إضافة للمفضلة').first;
    await tester.ensureVisible(favorite);
    await tester.tap(favorite);
    await tester.pump(const Duration(milliseconds: 150));

    await tester.tap(find.byTooltip('رجوع'));
    await tester.pump(const Duration(milliseconds: 250));
    await tester.tap(find.text('المفضلة').last);
    await tester.pump(const Duration(milliseconds: 250));

    expect(find.text('جريمة في قطار الموت'), findsOneWidget);
  });
}
