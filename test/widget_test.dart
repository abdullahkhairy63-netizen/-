import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:shared_preferences/shared_preferences.dart';
import 'package:the_little_detective/main.dart';

void main() {
  setUp(() {
    SharedPreferences.setMockInitialValues({});
  });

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
    await tester.pumpWidget(const LittleDetectiveApp());
    await tester.tap(find.text('الحلقات').first);
    await tester.pumpAndSettle();

    expect(find.text('جريمة في قطار الموت'), findsOneWidget);
    expect(find.textContaining('بيانات مرجعية محدودة'), findsOneWidget);
  });

  testWidgets('known legacy episode exposes only its confirmed Telegram qualities',
      (tester) async {
    await tester.pumpWidget(const LittleDetectiveApp());
    await tester.tap(find.text('الحلقات').first);
    await tester.pumpAndSettle();

    await tester.tap(find.text('جريمة في قطار الموت'));
    await tester.pumpAndSettle();

    expect(find.text('360p'), findsOneWidget);
    expect(find.text('1080p'), findsOneWidget);
    expect(find.text('فتح عبر Telegram'), findsNWidgets(2));
  });

  testWidgets('search finds imported characters by English name',
      (tester) async {
    await tester.pumpWidget(const LittleDetectiveApp());
    await tester.tap(find.text('البحث').first);
    await tester.pumpAndSettle();

    await tester.enterText(find.byType(TextField), 'Ai Haibara');
    await tester.pumpAndSettle();

    expect(find.text('آي هايبارا (شيهو ميانو)'), findsOneWidget);
  });

  testWidgets('favorites are stored locally and shown in favorites tab',
      (tester) async {
    await tester.pumpWidget(const LittleDetectiveApp());
    await tester.tap(find.text('الحلقات').first);
    await tester.pumpAndSettle();

    await tester.tap(find.byTooltip('إضافة للمفضلة').first);
    await tester.pumpAndSettle();
    await tester.tap(find.byTooltip('رجوع'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('المفضلة').last);
    await tester.pumpAndSettle();

    expect(find.text('جريمة في قطار الموت'), findsOneWidget);
  });
}
