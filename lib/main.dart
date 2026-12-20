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
  const _Section(this.title, this.icon);
  final String title;
  final IconData icon;
}

class DetectiveHomePage extends StatefulWidget {
  const DetectiveHomePage({super.key});

  @override
  State<DetectiveHomePage> createState() => _DetectiveHomePageState();
}

class _DetectiveHomePageState extends State<DetectiveHomePage> {
  int _selectedIndex = 0;
  _Section? _openedSection;

  static const _navigation = [
    _Section('الرئيسية', Icons.home_rounded),
    _Section('المفضلة', Icons.bookmark_border_rounded),
    _Section('الإعدادات', Icons.settings_outlined),
  ];

  static const _smallSections = [
    _Section('OVA و Specials', Icons.video_library_rounded),
    _Section('الشخصيات', Icons.people_alt_outlined),
    _Section('المانجا', Icons.menu_book_rounded),
    _Section('المسابقات', Icons.quiz_outlined),
    _Section('البحث', Icons.search_rounded),
    _Section('سجل المشاهدة', Icons.history_rounded),
    _Section('الإشعارات', Icons.notifications_none_rounded),
    _Section('الملف الشخصي', Icons.person_outline_rounded),
  ];

  @override
  Widget build(BuildContext context) {
    final current = _navigation[_selectedIndex];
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
                      sections: _smallSections,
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
                    NavigationDestination(icon: Icon(section.icon), label: section.title),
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

class _HomeContent extends StatelessWidget {
  const _HomeContent({super.key, required this.sections, required this.onOpen});

  final List<_Section> sections;
  final ValueChanged<_Section> onOpen;

  @override
  Widget build(BuildContext context) {
    const episodes = _Section('الحلقات', Icons.play_circle_fill_rounded);
    const movies = _Section('الأفلام', Icons.movie_rounded);
    const news = _Section('آخر الأخبار', Icons.newspaper_rounded);

    return ListView(
      padding: const EdgeInsets.fromLTRB(16, 10, 16, 24),
      children: [
        Container(
          padding: const EdgeInsets.all(20),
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
              SizedBox(height: 7),
              Text(
                'مرحبًا بك في عالم المتحري الصغير',
                style: TextStyle(fontSize: 23, height: 1.3, fontWeight: FontWeight.w900),
              ),
              SizedBox(height: 5),
              Text('تابع مغامرات كونان واكتشف كل جديد'),
            ],
          ),
        ),
        const SizedBox(height: 18),
        Row(
          children: [
            Expanded(
              flex: 3,
              child: _PrimaryTile(
                section: episodes,
                subtitle: 'تصفح الحلقات والمواسم',
                iconSize: 34,
                onTap: () => onOpen(episodes),
              ),
            ),
            const SizedBox(width: 10),
            Expanded(
              flex: 2,
              child: _PrimaryTile(
                section: movies,
                subtitle: 'كل الأفلام',
                iconSize: 28,
                compact: true,
                onTap: () => onOpen(movies),
              ),
            ),
          ],
        ),
        const SizedBox(height: 18),
        Row(
          children: [
            const Expanded(
              child: Text('آخر الأخبار', style: TextStyle(fontSize: 18, fontWeight: FontWeight.w900)),
            ),
            TextButton(
              onPressed: () => onOpen(news),
              child: const Text('عرض الكل'),
            ),
          ],
        ),
        _NewsFeature(onTap: () => onOpen(news)),
        const SizedBox(height: 20),
        const Text('استكشف المزيد', style: TextStyle(fontSize: 17, fontWeight: FontWeight.w800)),
        const SizedBox(height: 10),
        LayoutBuilder(
          builder: (context, constraints) {
            final width = (constraints.maxWidth - 20) / 3;
            return Wrap(
              spacing: 10,
              runSpacing: 10,
              children: [
                for (final section in sections)
                  SizedBox(
                    width: width,
                    child: _SmallTile(section: section, onTap: () => onOpen(section)),
                  ),
              ],
            );
          },
        ),
        const SizedBox(height: 18),
        const Card(
          child: Padding(
            padding: EdgeInsets.all(14),
            child: Row(
              children: [
                Icon(Icons.history_rounded, color: Color(0xFF8CB9FF), size: 25),
                SizedBox(width: 10),
                Expanded(child: Text('ستظهر هنا آخر حلقة توقفت عندها بعد بدء المشاهدة')),
                Icon(Icons.chevron_left_rounded),
              ],
            ),
          ),
        ),
      ],
    );
  }
}

class _PrimaryTile extends StatelessWidget {
  const _PrimaryTile({
    required this.section,
    required this.subtitle,
    required this.onTap,
    this.iconSize = 30,
    this.compact = false,
  });

  final _Section section;
  final String subtitle;
  final VoidCallback onTap;
  final double iconSize;
  final bool compact;

  @override
  Widget build(BuildContext context) {
    return Card(
      clipBehavior: Clip.antiAlias,
      child: InkWell(
        onTap: onTap,
        child: Container(
          constraints: BoxConstraints(minHeight: compact ? 118 : 142),
          padding: EdgeInsets.all(compact ? 13 : 16),
          decoration: BoxDecoration(
            gradient: LinearGradient(
              begin: Alignment.topRight,
              end: Alignment.bottomLeft,
              colors: compact
                  ? [const Color(0xFF26365A), const Color(0xFF171F32)]
                  : [const Color(0xFF174B86), const Color(0xFF172642)],
            ),
          ),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            mainAxisAlignment: MainAxisAlignment.spaceBetween,
            children: [
              Icon(section.icon, size: iconSize, color: const Color(0xFFB9D7FF)),
              Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(section.title, style: const TextStyle(fontSize: 17, fontWeight: FontWeight.w900)),
                  const SizedBox(height: 3),
                  Text(subtitle, style: const TextStyle(fontSize: 11, color: Colors.white70)),
                ],
              ),
            ],
          ),
        ),
      ),
    );
  }
}

class _NewsFeature extends StatelessWidget {
  const _NewsFeature({required this.onTap});
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    return Card(
      clipBehavior: Clip.antiAlias,
      child: InkWell(
        onTap: onTap,
        child: Container(
          height: 112,
          padding: const EdgeInsets.all(15),
          decoration: const BoxDecoration(
            gradient: LinearGradient(
              begin: Alignment.centerRight,
              end: Alignment.centerLeft,
              colors: [Color(0xFF39264D), Color(0xFF1A2033)],
            ),
          ),
          child: const Row(
            children: [
              DecoratedBox(
                decoration: BoxDecoration(color: Color(0x332D8CFF), borderRadius: BorderRadius.all(Radius.circular(15))),
                child: SizedBox(
                  width: 58,
                  height: 58,
                  child: Icon(Icons.newspaper_rounded, size: 30, color: Color(0xFFB9D7FF)),
                ),
              ),
              SizedBox(width: 13),
              Expanded(
                child: Column(
                  mainAxisAlignment: MainAxisAlignment.center,
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text('مركز أخبار المحقق كونان', style: TextStyle(fontWeight: FontWeight.w900, fontSize: 15)),
                    SizedBox(height: 5),
                    Text('آخر الإعلانات والتحديثات ستظهر هنا', style: TextStyle(fontSize: 11, color: Colors.white70)),
                  ],
                ),
              ),
              Icon(Icons.arrow_back_ios_new_rounded, size: 16),
            ],
          ),
        ),
      ),
    );
  }
}

class _SmallTile extends StatelessWidget {
  const _SmallTile({required this.section, required this.onTap});
  final _Section section;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    return Card(
      clipBehavior: Clip.antiAlias,
      child: InkWell(
        onTap: onTap,
        child: SizedBox(
          height: 82,
          child: Padding(
            padding: const EdgeInsets.symmetric(horizontal: 5, vertical: 10),
            child: Column(
              mainAxisAlignment: MainAxisAlignment.center,
              children: [
                Icon(section.icon, color: const Color(0xFF8CB9FF), size: 22),
                const SizedBox(height: 6),
                Text(
                  section.title,
                  textAlign: TextAlign.center,
                  maxLines: 2,
                  overflow: TextOverflow.ellipsis,
                  style: const TextStyle(fontWeight: FontWeight.w700, fontSize: 11),
                ),
              ],
            ),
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
              decoration: BoxDecoration(color: const Color(0xFF172642), borderRadius: BorderRadius.circular(22)),
              child: Padding(
                padding: const EdgeInsets.all(20),
                child: Icon(section.icon, size: 42, color: const Color(0xFF8CB9FF)),
              ),
            ),
            const SizedBox(height: 16),
            Text(section.title, style: const TextStyle(fontSize: 22, fontWeight: FontWeight.w800)),
            const SizedBox(height: 8),
            Text(
              'المحتوى الحقيقي لهذا القسم لم يتم تحميله بعد.',
              textAlign: TextAlign.center,
              style: TextStyle(color: Theme.of(context).colorScheme.onSurfaceVariant),
            ),
            const SizedBox(height: 10),
            const Text(
              'لن نعرض بيانات تجريبية أو روابط غير معتمدة على أنها محتوى حقيقي.',
              textAlign: TextAlign.center,
              style: TextStyle(fontSize: 12, color: Colors.white54),
            ),
          ],
        ),
      ),
    );
  }
}
