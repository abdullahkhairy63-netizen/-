import 'package:flutter_test/flutter_test.dart';
import 'package:the_little_detective/main.dart';

void main() {
  testWidgets('home screen shows the app identity and primary sections',
      (tester) async {
    await tester.pumpWidget(const LittleDetectiveApp());

    expect(find.text('المتحري الصغير'), findsOneWidget);
    expect(find.text('مرحبًا بك في عالم المتحري الصغير'), findsOneWidget);
    expect(find.text('الحلقات'), findsOneWidget);
    expect(find.text('الأفلام'), findsOneWidget);
    expect(find.text('آخر الأخبار'), findsOneWidget);
  });
}
