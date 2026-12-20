import 'package:flutter_test/flutter_test.dart';
import 'package:the_little_detective/main.dart';

void main() {
  testWidgets('home screen shows the app identity', (tester) async {
    await tester.pumpWidget(const LittleDetectiveApp());
    expect(find.text('المتحري الصغير'), findsOneWidget);
    expect(find.text('اكتشف المحتوى'), findsOneWidget);
  });
}
