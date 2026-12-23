import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:shared_preferences/shared_preferences.dart';
import 'package:the_little_detective/main.dart';

void main() {
  setUp(() {
    SharedPreferences.setMockInitialValues({});
  });

  Future<void> settlePage(WidgetTester tester) async {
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

  testWidgets('episodes section stays empty until real content is published',
      (tester) async {
    await openSection(tester, 'الحلقات');

    expect(find.text('لا توجد عناصر منشورة في هذا القسم حاليًا.'), findsOneWidget);
    expect(find.text('جريمة في قطار الموت'), findsNothing);
  });

  testWidgets('empty episode catalog never exposes invented playback qualities',
      (tester) async {
    await openSection(tester, 'الحلقات');

    expect(find.text('360p'), findsNothing);
    expect(find.text('1080p'), findsNothing);
    expect(find.text('فتح عبر Telegram'), findsNothing);
  });

  testWidgets('search remains available with an empty catalog',
      (tester) async {
    await openSection(tester, 'البحث');

    final field = find.byType(TextField);
    expect(field, findsOneWidget);
    await tester.enterText(field, 'Ai Haibara');
    await tester.pump(const Duration(milliseconds: 300));

    expect(find.text('لا توجد نتائج مطابقة في المحتوى المتاح.'), findsOneWidget);
    expect(find.text('آي هايبارا (شيهو ميانو)'), findsNothing);
  });

  testWidgets('favorites tab displays the empty state before any real content is saved',
      (tester) async {
    await tester.pumpWidget(const LittleDetectiveApp());
    await settlePage(tester);

    await tester.tap(find.text('المفضلة').last);
    await settlePage(tester);

    expect(find.text('قائمتك فارغة'), findsOneWidget);
  });
}
