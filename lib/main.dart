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
          primary: Color(0xFF287BFF),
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

class _Section {
  const _Section(this.title, this.icon, {this.description = 'سيظهر المحتوى هنا بعد ربط مصدر البيانات.'});
  final String title;
  final IconData icon;
  final String description;
}

class _DetectiveHomePageState extends State<DetectiveHomePage> {
  int _selectedIndex = 0;
  _Section? _openedSection;

  static const _navigation = [
    _Section('الرئيسية', Icons.home_rounded),
    _Section('الحلقات', Icons.play_circle_outline_rounded),
    _Section('الأفلام', Icons.movie_outlined),
    _Section('المفضلة', Icons.bookmark_border_rounded),
    _Section('الإعدادات', Icons.settings_outlined),
  ];

  static const _discover = [
    _Section('الحلقات', Icons.live_tv_rounded),
    _Section('الأفلام', Icons.movie_rounded),
    _Section('OVA و Specials', Icons.video_library_rounded),
    _Section('الشخصيات', Icons.people_alt_outlined),
    _Section('الأخبار', Icons.newspaper_rounded),
    _Section('المانجا', Icons.menu_book_rounded),
    _Section('المسابقات', Icons.quiz_outlined),
    _Section('سجل المشاهدة', Icons.history_rounded),
  ];

  @override
  Widget build(BuildContext context) {
    final current = _openedSection ?? _navigation[_selectedIndex];
    return Directionality(
      textDirection: TextDirection.rtl,
      child: Scaffold(
        appBar: AppBar(
          leading: _openedSection == null
              ? null
              : IconButton(
                  tooltip: 'رجوع',
                  onPressed: () => setState(() => _openedSection = null),
                  icon: const Icon(Icons.arrow_back_rounded),
                ),
          title: Text(
            _openedSection?.title ?? 'المتحري الصغير',
            style: const TextStyle(fontWeight: FontWeight.w800, letterSpacing: .2),
          ),
          actions: [
            IconButton(
              tooltip: 'الإشعارات',
              onPressed: () => _openSection(const _Section('الإشعارات', Icons.notifications_none_rounded)),
              icon: const Icon(Icons.notifications_none_rounded),
            ),
          ],
        ),
        body: AnimatedSwitcher(
          duration: const Duration(milliseconds: 180),
          child: _openedSection != null
              ? _CatalogSectionPage(key: ValueKey(_openedSection!.title), section: _openedSection!)
              : _selectedIndex == 0
                  ? _HomeContent(
                      key: const ValueKey('home'),
                      sections: _discover,
                      onOpen: _openSection,
                    )
                  : _CatalogSectionPage(
                      key: ValueKey(current.title),
                      section: current,
                    ),
        ),
        bottomNavigationBar: _openedSection == null
            ? NavigationBar(
                selectedIndex: _selectedIndex,
                onDestinationSelected: (index) => setState(() => _selectedIndex = index),
                destinations: [
                  for (final section in _navigation)
                    NavigationDestination(
                      icon: Icon(section.icon),
                      label: section.title,
                    ),
                ],
              )
            : null,
      ),
    );
  }

  void _openSection(_Section section) {
    setState(() => _openedSection = section);
  }
}

class DetectiveHomePage extends StatefulWidget {
  const DetectiveHomePage({super.key});

  @override
  State<DetectiveHomePage> createState() => _DetectiveHomePageState();
}

class _HomeContent extends StatelessWidget {
  const _HomeContent({super.key, required this.sections, required this.onOpen});

  final List<_Section> sections;
  final ValueChanged<_Section> onOpen;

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
        LayoutBuilder(
          builder: (context, constraints) {
            final tileWidth = (constraints.maxWidth - 10) / 2;
            return Wrap(
              spacing: 10,
              runSpacing: 10,
              children: [
                for (final section in sections)
                  SizedBox(
                    width: tileWidth,
                    child: _QuickTile(section: section, onTap: () => onOpen(section)),
                  ),
              ],
            );
          },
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
                Expanded(child: Text('ستظهر هنا الحلقات التي بدأت مشاهدتها')),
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
  const _QuickTile({required this.section, required this.onTap});

  final _Section section;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    return Card(
      clipBehavior: Clip.antiAlias,
      child: InkWell(
        onTap: onTap,
        child: Padding(
          padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 18),
          child: Row(
            children: [
              Icon(section.icon, color: const Color(0xFF8CB9FF)),
              const SizedBox(width: 9),
              Expanded(
                child: Text(
                  section.title,
                  style: const TextStyle(fontWeight: FontWeight.w700),
                ),
              ),
              const Icon(Icons.chevron_left_rounded, size: 18),
            ],
          ),
        ),
      ),
    );
  }
}

class _CatalogSectionPage extends StatelessWidget {
  const _CatalogSectionPage({super.key, required this.section});

  final _Section section;

  @override
  Widget build(BuildContext context) {
    return Center(
      child: Padding(
        padding: const EdgeInsets.all(28),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            DecoratedBox(
              decoration: BoxDecoration(
                color: const Color(0xFF172642),
                borderRadius: BorderRadius.circular(22),
              ),
              child: Padding(
                padding: const EdgeInsets.all(20),
                child: Icon(section.icon, size: 42, color: const Color(0xFF8CB9FF)),
              ),
            ),
            const SizedBox(height: 16),
            Text(
              section.title,
              style: const TextStyle(fontSize: 22, fontWeight: FontWeight.w800),
            ),
            const SizedBox(height: 8),
            Text(
              section.description,
              textAlign: TextAlign.center,
              style: TextStyle(color: Theme.of(context).colorScheme.onSurfaceVariant),
            ),
            const SizedBox(height: 16),
            const Text(
              'لم يتم ربط بيانات هذا القسم بعد. لن نعرض محتوى تجريبيًا على أنه حقيقي.',
              textAlign: TextAlign.center,
              style: TextStyle(fontSize: 12, color: Colors.white54),
            ),
          ],
        ),
      ),
    );
  }
}
