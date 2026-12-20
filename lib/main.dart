import 'package:flutter/material.dart';
import 'package:flutter_localizations/flutter_localizations.dart';

void main() {
  WidgetsFlutterBinding.ensureInitialized();
  runApp(const LittleDetectiveApp());
}

class LittleDetectiveApp extends StatelessWidget {
  const LittleDetectiveApp({super.key});

  @override
  Widget build(BuildContext context) {
    const background = Color(0xFF090D18);
    const surface = Color(0xFF121A2B);
    const accent = Color(0xFF287BFF);
    return MaterialApp(
      debugShowCheckedModeBanner: false,
      title: 'المتحري الصغير',
      locale: const Locale('ar'),
      supportedLocales: const [Locale('ar'), Locale('en')],
      localizationsDelegates: GlobalMaterialLocalizations.delegates,
      theme: ThemeData(
        brightness: Brightness.dark,
        scaffoldBackgroundColor: background,
        colorScheme: const ColorScheme.dark(
          primary: accent,
          secondary: Color(0xFF8A5CFF),
          surface: surface,
        ),
        useMaterial3: true,
        appBarTheme: const AppBarTheme(
          backgroundColor: background,
          centerTitle: true,
          elevation: 0,
        ),
        cardTheme: CardThemeData(
          color: surface,
          elevation: 0,
          shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(18)),
        ),
      ),
      home: const DetectiveHomePage(),
    );
  }
}

class DetectiveHomePage extends StatefulWidget {
  const DetectiveHomePage({super.key});

  @override
  State<DetectiveHomePage> createState() => _DetectiveHomePageState();
}

class _DetectiveHomePageState extends State<DetectiveHomePage> {
  int _selectedIndex = 0;

  static const _sections = [
    ('الرئيسية', Icons.home_rounded),
    ('الحلقات', Icons.play_circle_outline_rounded),
    ('الأفلام', Icons.movie_outlined),
    ('المفضلة', Icons.bookmark_border_rounded),
    ('الإعدادات', Icons.settings_outlined),
  ];

  @override
  Widget build(BuildContext context) {
    final title = _sections[_selectedIndex].$1;
    return Directionality(
      textDirection: TextDirection.rtl,
      child: Scaffold(
        appBar: AppBar(
          title: const Text(
            'المتحري الصغير',
            style: TextStyle(fontWeight: FontWeight.w800, letterSpacing: .2),
          ),
          actions: [
            IconButton(
              tooltip: 'الإشعارات',
              onPressed: () => _showComingSoon('الإشعارات'),
              icon: const Icon(Icons.notifications_none_rounded),
            ),
          ],
        ),
        body: AnimatedSwitcher(
          duration: const Duration(milliseconds: 220),
          child: _selectedIndex == 0
              ? const _HomeContent(key: ValueKey('home'))
              : _SectionPlaceholder(
                  key: ValueKey(title),
                  title: title,
                  icon: _sections[_selectedIndex].$2,
                ),
        ),
        bottomNavigationBar: NavigationBar(
          selectedIndex: _selectedIndex,
          onDestinationSelected: (index) => setState(() => _selectedIndex = index),
          destinations: [
            for (final section in _sections)
              NavigationDestination(
                icon: Icon(section.$2),
                label: section.$1,
              ),
          ],
        ),
      ),
    );
  }

  void _showComingSoon(String section) {
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(content: Text('$section — قيد التجهيز')),
    );
  }
}

class _HomeContent extends StatelessWidget {
  const _HomeContent({super.key});

  @override
  Widget build(BuildContext context) {
    return ListView(
      padding: const EdgeInsets.fromLTRB(16, 12, 16, 24),
      children: [
        Container(
          padding: const EdgeInsets.all(22),
          decoration: BoxDecoration(
            borderRadius: BorderRadius.circular(24),
            gradient: const LinearGradient(
              begin: Alignment.topRight,
              end: Alignment.bottomLeft,
              colors: [Color(0xFF173D75), Color(0xFF241B49), Color(0xFF121A2B)],
            ),
            border: Border.all(color: Colors.white.withValues(alpha: .08)),
          ),
          child: const Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text('كل لغز له حل...', style: TextStyle(color: Color(0xFFB8D5FF))),
              SizedBox(height: 8),
              Text(
                'مرحبًا بك في عالم\nالمتحري الصغير',
                style: TextStyle(fontSize: 25, height: 1.35, fontWeight: FontWeight.w900),
              ),
              SizedBox(height: 8),
              Text('الحلقات والأفلام والأخبار في مكان واحد'),
            ],
          ),
        ),
        const SizedBox(height: 24),
        const Text('اكتشف المحتوى', style: TextStyle(fontSize: 18, fontWeight: FontWeight.w800)),
        const SizedBox(height: 12),
        const Wrap(
          spacing: 10,
          runSpacing: 10,
          children: [
            _QuickTile(label: 'الحلقات', icon: Icons.live_tv_rounded),
            _QuickTile(label: 'الأفلام', icon: Icons.movie_rounded),
            _QuickTile(label: 'OVA و Specials', icon: Icons.video_library_rounded),
            _QuickTile(label: 'الشخصيات', icon: Icons.people_alt_outlined),
            _QuickTile(label: 'المانجا', icon: Icons.menu_book_rounded),
            _QuickTile(label: 'المسابقات', icon: Icons.quiz_outlined),
          ],
        ),
        const SizedBox(height: 24),
        const Text('أكمل المشاهدة', style: TextStyle(fontSize: 18, fontWeight: FontWeight.w800)),
        const SizedBox(height: 10),
        const Card(
          child: Padding(
            padding: EdgeInsets.all(16),
            child: Row(
              children: [
                Icon(Icons.history_rounded, color: Color(0xFF8CB9FF), size: 28),
                SizedBox(width: 12),
                Expanded(child: Text('سيظهر هنا آخر ما شاهدته')),
                Icon(Icons.chevron_left_rounded),
              ],
            ),
          ),
        ),
      ],
    );
  }
}

class _QuickTile extends StatelessWidget {
  const _QuickTile({required this.label, required this.icon});

  final String label;
  final IconData icon;

  @override
  Widget build(BuildContext context) {
    return SizedBox(
      width: (MediaQuery.sizeOf(context).width - 42) / 2,
      child: Card(
        child: Padding(
          padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 18),
          child: Row(
            children: [
              Icon(icon, color: const Color(0xFF8CB9FF)),
              const SizedBox(width: 9),
              Flexible(child: Text(label, style: const TextStyle(fontWeight: FontWeight.w700))),
            ],
          ),
        ),
      ),
    );
  }
}

class _SectionPlaceholder extends StatelessWidget {
  const _SectionPlaceholder({super.key, required this.title, required this.icon});

  final String title;
  final IconData icon;

  @override
  Widget build(BuildContext context) {
    return Center(
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          Icon(icon, size: 54, color: const Color(0xFF8CB9FF)),
          const SizedBox(height: 12),
          Text(title, style: const TextStyle(fontSize: 22, fontWeight: FontWeight.w800)),
          const SizedBox(height: 6),
          const Text('القسم قيد التجهيز'),
        ],
      ),
    );
  }
}
