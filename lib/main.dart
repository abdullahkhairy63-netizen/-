import 'package:cached_network_image/cached_network_image.dart';
import 'package:firebase_core/firebase_core.dart';
import 'package:flutter/material.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:shared_preferences/shared_preferences.dart';
import 'package:url_launcher/url_launcher.dart';

import 'data/local_library.dart';
import 'pages/staff_access_page.dart';
import 'pages/notifications_page.dart';

import 'data/reference_content_repository.dart';
import 'models/episode.dart';
import 'models/platform_config.dart';
import 'services/episode_route_resolver.dart';

Future<void> main() async {
  WidgetsFlutterBinding.ensureInitialized();
  await Firebase.initializeApp();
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
              tooltip: 'طلب صلاحية مشرف',
              onPressed: () => Navigator.of(context).push(
                MaterialPageRoute<void>(
                  builder: (_) => const StaffAccessPage(),
                ),
              ),
              icon: const Icon(Icons.admin_panel_settings_outlined),
            ),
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
              ? _CatalogSectionPage(
                  key: ValueKey(_openedSection!.title),
                  section: _openedSection!,
                )
              : _selectedIndex == 0
                  ? _HomeContent(
                      key: const ValueKey('home'),
                      sections: _smallSections,
                      onOpen: _openSection,
                    )
                  : _selectedIndex == 1
                      ? const _FavoritesPage()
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
      key: const ValueKey('home-scroll'),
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
                    Text('لا توجد أخبار مستوردة بعد؛ ستظهر أخبار الإدارة عند ربط الخادم', style: TextStyle(fontSize: 11, color: Colors.white70)),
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
    if (section.title == 'الإشعارات') {
      return const NotificationsPage();
    }
    return FutureBuilder<ReferenceContent>(
      future: ReferenceContentRepository.load(),
      builder: (context, snapshot) {
        if (snapshot.connectionState != ConnectionState.done) {
          return const Center(child: CircularProgressIndicator());
        }
        if (snapshot.hasError || !snapshot.hasData) {
          return _emptyState(
            context,
            'تعذر تحميل المحتوى',
            'تحقق من ملفات بيانات التطبيق ثم أعد المحاولة.',
          );
        }
        return _buildSection(context, snapshot.data!);
      },
    );
  }

  Widget _buildSection(BuildContext context, ReferenceContent content) {
    if (section.title == 'الحلقات') {
      final items = content.episodes
          .where((item) => item['status'] == 'published')
          .toList()
        ..sort((a, b) => _number(a, 'episodeNumber').compareTo(_number(b, 'episodeNumber')));
      return _episodeList(context, items, 'الحلقات');
    }
    if (section.title == 'الأفلام') {
      final items = [...content.movies]
        ..sort((a, b) => _number(a, 'episodeNumber').compareTo(_number(b, 'episodeNumber')));
      return _episodeList(context, items, 'الأفلام');
    }
    if (section.title == 'OVA و Specials') {
      final items = content.episodes
          .where((item) => item['status'] == 'published' && item['type'] == 'special')
          .toList();
      return _episodeList(context, items, 'الأعمال الخاصة');
    }
    if (section.title == 'الشخصيات') {
      return _characterList(context, content.characters);
    }
    if (section.title == 'البحث') {
      return _SearchPage(content: content);
    }
    if (section.title == 'المسابقات') {
      return _triviaList(context, content.trivia);
    }
    if (section.title == 'المانجا') {
      return _mangaList(context, content.manga);
    }
    if (section.title == 'آخر الأخبار') {
      if (content.news.isEmpty) {
        return _emptyState(
          context,
          'لا توجد أخبار مستوردة',
          'الموقع المرجعي لا يحتوي على قائمة أخبار ثابتة داخل ملفات البداية. ستظهر الأخبار عند توصيل قاعدة بيانات التطبيق وإضافتها من لوحة الإدارة.',
        );
      }
      return ListView(
        padding: const EdgeInsets.all(16),
        children: [
          for (final item in content.news)
            Card(
              child: ListTile(
                title: Text(_string(item, 'title')),
                subtitle: Text(_string(item, 'content'), maxLines: 3, overflow: TextOverflow.ellipsis),
              ),
            ),
        ],
      );
    }
    return _emptyState(
      context,
      section.title,
      'القسم موجود ضمن خطة التطبيق، وسيتم ربط بياناته ووظائفه في مرحلة الاستكمال.',
    );
  }

  Widget _episodeList(
    BuildContext context,
    List<Map<String, dynamic>> items,
    String label,
  ) {
    return ListView(
      key: const ValueKey('catalog-scroll'),
      padding: const EdgeInsets.fromLTRB(14, 12, 14, 24),
      children: [
        _sourceNote(
          'بيانات مرجعية محدودة',
          'المعروض هو السجل الثابت الموجود في مستودع الموقع فقط، وليس أرشيف الحلقات الكامل. روابط المشاهدة والجودات تُدار من لوحة الأدمن ولم نضع روابط تجريبية.',
        ),
        const SizedBox(height: 8),
        if (items.isEmpty)
          _emptyCard('لا توجد عناصر منشورة في هذا القسم حاليًا.')
        else
          for (final item in items)
            Card(
              margin: const EdgeInsets.only(bottom: 9),
              child: ListTile(
                leading: CircleAvatar(
                  backgroundColor: const Color(0xFF1D355B),
                  child: Text(
                    _number(item, 'episodeNumber').toString(),
                    style: const TextStyle(fontWeight: FontWeight.w800, color: Color(0xFFB9D7FF)),
                  ),
                ),
                title: Text(
                  _string(item, 'title', 'بدون عنوان'),
                  maxLines: 2,
                  overflow: TextOverflow.ellipsis,
                  style: const TextStyle(fontWeight: FontWeight.w800),
                ),
                subtitle: Text(
                  [
                    if (_number(item, 'seasonNumber') > 0) 'الموسم ${_number(item, 'seasonNumber')}',
                    if (_string(item, 'arc').isNotEmpty) _string(item, 'arc'),
                    if (_string(item, 'duration').isNotEmpty) _string(item, 'duration'),
                  ].join(' • '),
                  maxLines: 2,
                  overflow: TextOverflow.ellipsis,
                ),
                trailing: _FavoriteButton(contentId: _string(item, 'id')),
                onTap: () => _openEpisodeRoute(context, item),
              ),
            ),
        const SizedBox(height: 4),
        Text(
          'عدد عناصر $label المعروضة: ${items.length}',
          textAlign: TextAlign.center,
          style: const TextStyle(color: Colors.white54, fontSize: 12),
        ),
      ],
    );
  }

  void _openEpisodeRoute(BuildContext context, Map<String, dynamic> item) {
    List<EpisodeMediaLink> readLinks(String key) {
      final raw = item[key];
      if (raw is! List) return const [];
      return raw
          .whereType<Map>()
          .map((value) => EpisodeMediaLink.fromJson(Map<String, dynamic>.from(value)))
          .toList(growable: false);
    }

    final episode = Episode(
      number: _number(item, 'episodeNumber'),
      title: _string(item, 'title', 'الحلقة'),
      season: _number(item, 'seasonNumber'),
      synopsis: _string(item, 'description'),
      legacyLinks: readLinks('watchLinks'),
      videoSources: readLinks('videoSources'),
    );

    // Until the app's own remote admin configuration is provisioned, this is
    // only the documented bootstrap cutoff. The resolver itself remains
    // configuration-driven and does not guess any opaque Telegram start token.
    final config = PlatformConfig.fromMap(null);
    final route = EpisodeRouteResolver(
      legacyCutoff: config.legacyEpisodeCutoff,
    ).resolve(episode);

    if (route.kind == EpisodeRouteKind.unavailable) {
      showDialog<void>(
        context: context,
        builder: (dialogContext) => AlertDialog(
          title: const Text('المشاهدة غير متاحة'),
          content: Text(route.message ?? 'لم يضف الأدمن رابط مشاهدة لهذه الحلقة بعد.'),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(dialogContext),
              child: const Text('حسنًا'),
            ),
          ],
        ),
      );
      return;
    }

    showModalBottomSheet<void>(
      context: context,
      backgroundColor: const Color(0xFF121A2B),
      builder: (sheetContext) => Directionality(
        textDirection: TextDirection.rtl,
        child: SafeArea(
          child: Padding(
            padding: const EdgeInsets.fromLTRB(18, 18, 18, 22),
            child: Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(episode.title, style: const TextStyle(fontSize: 18, fontWeight: FontWeight.w900)),
                const SizedBox(height: 6),
                const Text(
                  'اختر الجودة المتاحة. سيتم فتح الرابط الدقيق الذي أضافه صاحب المحتوى.',
                  style: TextStyle(color: Colors.white70, fontSize: 12),
                ),
                const SizedBox(height: 12),
                for (final link in route.options)
                  Card(
                    child: ListTile(
                      leading: const Icon(Icons.play_circle_fill_rounded, color: Color(0xFF8CB9FF)),
                      title: Text(link.quality),
                      subtitle: Text(link.label ?? (route.kind == EpisodeRouteKind.telegram ? 'فتح عبر Telegram' : 'مصدر فيديو')),
                      onTap: () async {
                        Navigator.pop(sheetContext);
                        if (route.kind == EpisodeRouteKind.telegram) {
                          final opened = await launchUrl(
                            link.uri,
                            mode: LaunchMode.externalApplication,
                          );
                          if (!opened && context.mounted) {
                            ScaffoldMessenger.of(context).showSnackBar(
                              const SnackBar(content: Text('تعذر فتح الرابط. تأكد من تثبيت Telegram.')),
                            );
                          }
                        } else if (context.mounted) {
                          ScaffoldMessenger.of(context).showSnackBar(
                            const SnackBar(content: Text('مصدر الفيديو محفوظ، وسيُفعّل المشغل الداخلي بعد ربط إعدادات الخادم.')),
                          );
                        }
                      },
                    ),
                  ),
                if (route.message != null)
                  Padding(
                    padding: const EdgeInsets.only(top: 8),
                    child: Text(route.message!, style: const TextStyle(color: Colors.white60)),
                  ),
              ],
            ),
          ),
        ),
      ),
    );
  }

  Widget _characterList(BuildContext context, List<Map<String, dynamic>> items) {
    return ListView(
      padding: const EdgeInsets.all(14),
      children: [
        _sourceNote('ملفات الشخصيات', 'تم استيراد ملفات الشخصيات التعريفية من بيانات الموقع المرجعي.'),
        const SizedBox(height: 8),
        for (final item in items)
          Card(
            margin: const EdgeInsets.only(bottom: 9),
            child: ListTile(
              contentPadding: const EdgeInsets.symmetric(horizontal: 12, vertical: 7),
              leading: _portrait(_string(item, 'portraitImage')),
              title: Text(_string(item, 'nameAr'), style: const TextStyle(fontWeight: FontWeight.w800)),
              subtitle: Text(
                [
                  _string(item, 'nameEn'),
                  _string(item, 'aliasAr'),
                  _string(item, 'roleAr'),
                ].where((value) => value.isNotEmpty).join(' • '),
                maxLines: 2,
                overflow: TextOverflow.ellipsis,
              ),
              isThreeLine: true,
              onTap: () => _showCharacterDetails(context, item),
            ),
          ),
      ],
    );
  }

  void _showCharacterDetails(BuildContext context, Map<String, dynamic> item) {
    showModalBottomSheet<void>(
      context: context,
      isScrollControlled: true,
      backgroundColor: const Color(0xFF121A2B),
      builder: (context) => Directionality(
        textDirection: TextDirection.rtl,
        child: SafeArea(
          child: SingleChildScrollView(
            padding: const EdgeInsets.fromLTRB(20, 18, 20, 28),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Center(child: _portrait(_string(item, 'portraitImage'))),
                const SizedBox(height: 14),
                Text(_string(item, 'nameAr'), style: const TextStyle(fontSize: 22, fontWeight: FontWeight.w900)),
                Text(_string(item, 'nameEn'), style: const TextStyle(color: Colors.white60)),
                const SizedBox(height: 12),
                if (_string(item, 'aliasAr').isNotEmpty)
                  Text('الاسم المستعار: ${_string(item, 'aliasAr')}'),
                if (_string(item, 'roleAr').isNotEmpty)
                  Padding(
                    padding: const EdgeInsets.only(top: 7),
                    child: Text(_string(item, 'roleAr'), style: const TextStyle(color: Color(0xFFB9D7FF))),
                  ),
                const SizedBox(height: 14),
                Text(_string(item, 'bioAr'), style: const TextStyle(height: 1.65)),
                const SizedBox(height: 12),
                Align(
                  alignment: Alignment.centerLeft,
                  child: _FavoriteButton(contentId: _string(item, 'id')),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }

  Widget _triviaList(BuildContext context, List<Map<String, dynamic>> items) {
    return ListView(
      padding: const EdgeInsets.all(14),
      children: [
        _sourceNote('اختبارات المعلومات', 'أسئلة الموقع المرجعي مع خياراتها. افتح السؤال لإظهار الإجابة والتفسير.'),
        const SizedBox(height: 8),
        for (final item in items.where((entry) => entry['isActive'] == true))
          _TriviaCard(item: item),
      ],
    );
  }

  Widget _mangaList(BuildContext context, List<Map<String, dynamic>> items) {
    return ListView(
      padding: const EdgeInsets.all(14),
      children: [
        _sourceNote('فهرس المانجا', 'تم استيراد بيانات تعريفية للفصول فقط. صفحات المانجا المصورة لم تُنقل إلى التطبيق.'),
        const SizedBox(height: 8),
        for (final item in items)
          Card(
            margin: const EdgeInsets.only(bottom: 9),
            child: ListTile(
              leading: const CircleAvatar(
                backgroundColor: Color(0xFF39243D),
                child: Icon(Icons.menu_book_rounded, color: Color(0xFFE8B9FF)),
              ),
              title: Text(_string(item, 'titleAr'), style: const TextStyle(fontWeight: FontWeight.w800)),
              subtitle: Text(
                '${_string(item, 'fileNumber')} • المجلد ${_number(item, 'volume')} • ${_string(item, 'arcAr')}',
                maxLines: 2,
                overflow: TextOverflow.ellipsis,
              ),
            ),
          ),
      ],
    );
  }

  Widget _portrait(String url) {
    if (url.isEmpty) {
      return const CircleAvatar(child: Icon(Icons.person_rounded));
    }
    return ClipRRect(
      borderRadius: BorderRadius.circular(12),
      child: CachedNetworkImage(
        imageUrl: url,
        width: 58,
        height: 68,
        fit: BoxFit.cover,
        placeholder: (context, url) => const SizedBox(
          width: 58,
          height: 68,
          child: Center(child: CircularProgressIndicator(strokeWidth: 2)),
        ),
        errorWidget: (context, url, error) => const SizedBox(
          width: 58,
          height: 68,
          child: Icon(Icons.person_outline_rounded),
        ),
      ),
    );
  }

  Widget _sourceNote(String title, String body) {
    return Card(
      color: const Color(0xFF172642),
      child: Padding(
        padding: const EdgeInsets.all(13),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(title, style: const TextStyle(fontWeight: FontWeight.w800, color: Color(0xFFB9D7FF))),
            const SizedBox(height: 5),
            Text(body, style: const TextStyle(fontSize: 12, color: Colors.white70, height: 1.45)),
          ],
        ),
      ),
    );
  }

  Widget _emptyCard(String message) {
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(20),
        child: Text(message, textAlign: TextAlign.center),
      ),
    );
  }

  Widget _emptyState(BuildContext context, String title, String message) {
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
            Text(title, style: const TextStyle(fontSize: 20, fontWeight: FontWeight.w800)),
            const SizedBox(height: 8),
            Text(
              message,
              textAlign: TextAlign.center,
              style: TextStyle(color: Theme.of(context).colorScheme.onSurfaceVariant, height: 1.5),
            ),
          ],
        ),
      ),
    );
  }

  static String _string(Map<String, dynamic> item, String key, [String fallback = '']) {
    return (item[key] as String?) ?? fallback;
  }

  static int _number(Map<String, dynamic> item, String key) {
    return (item[key] as num?)?.toInt() ?? 0;
  }
}

class _FavoriteButton extends StatefulWidget {
  const _FavoriteButton({required this.contentId});
  final String contentId;

  @override
  State<_FavoriteButton> createState() => _FavoriteButtonState();
}

class _FavoriteButtonState extends State<_FavoriteButton> {
  bool _favorite = false;
  bool _ready = false;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    final preferences = await SharedPreferences.getInstance();
    final value = LocalLibrary(preferences).isFavorite(widget.contentId);
    if (mounted) setState(() { _favorite = value; _ready = true; });
  }

  Future<void> _toggle() async {
    if (widget.contentId.isEmpty) return;
    final preferences = await SharedPreferences.getInstance();
    final next = !_favorite;
    await LocalLibrary(preferences).setFavorite(widget.contentId, next);
    if (mounted) setState(() => _favorite = next);
  }

  @override
  Widget build(BuildContext context) {
    return IconButton(
      tooltip: _favorite ? 'إزالة من المفضلة' : 'إضافة للمفضلة',
      onPressed: _ready ? _toggle : null,
      icon: Icon(
        _favorite ? Icons.bookmark_rounded : Icons.bookmark_border_rounded,
        color: _favorite ? const Color(0xFF8CB9FF) : Colors.white60,
      ),
    );
  }
}

class _FavoritesPage extends StatelessWidget {
  const _FavoritesPage();

  Future<List<Map<String, dynamic>>> _loadFavorites() async {
    final preferences = await SharedPreferences.getInstance();
    final ids = LocalLibrary(preferences).favoriteIds;
    final content = await ReferenceContentRepository.load();
    final all = <Map<String, dynamic>>[
      ...content.episodes,
      ...content.movies,
      ...content.characters,
      ...content.manga,
    ];
    return all.where((item) => ids.contains(item['id'])).toList(growable: false);
  }

  @override
  Widget build(BuildContext context) {
    return FutureBuilder<List<Map<String, dynamic>>>(
      future: _loadFavorites(),
      builder: (context, snapshot) {
        if (!snapshot.hasData) {
          if (snapshot.hasError) {
            return const Center(child: Text('تعذر تحميل المفضلة'));
          }
          return const Center(child: CircularProgressIndicator());
        }
        final items = snapshot.data!;
        if (items.isEmpty) {
          return const Center(
            child: Padding(
              padding: EdgeInsets.all(28),
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  Icon(Icons.bookmark_border_rounded, size: 48, color: Color(0xFF8CB9FF)),
                  SizedBox(height: 12),
                  Text('قائمتك فارغة', style: TextStyle(fontSize: 20, fontWeight: FontWeight.w800)),
                  SizedBox(height: 6),
                  Text('أضف الحلقات أو الأفلام أو الشخصيات إلى المفضلة لتجدها هنا.', textAlign: TextAlign.center),
                ],
              ),
            ),
          );
        }
        return ListView(
          padding: const EdgeInsets.all(14),
          children: [
            for (final item in items)
              Card(
                margin: const EdgeInsets.only(bottom: 8),
                child: ListTile(
                  title: Text((item['title'] as String?) ?? (item['nameAr'] as String?) ?? 'عنصر محفوظ'),
                  subtitle: Text((item['nameEn'] as String?) ?? (item['arc'] as String?) ?? ''),
                  trailing: _FavoriteButton(contentId: (item['id'] as String?) ?? ''),
                ),
              ),
          ],
        );
      },
    );
  }
}

class _SearchPage extends StatefulWidget {
  const _SearchPage({required this.content});
  final ReferenceContent content;

  @override
  State<_SearchPage> createState() => _SearchPageState();
}

class _SearchPageState extends State<_SearchPage> {
  String _query = '';

  @override
  Widget build(BuildContext context) {
    final entries = <Map<String, dynamic>>[
      ...widget.content.episodes.map((item) => {...item, '_kind': 'حلقة'}),
      ...widget.content.movies.map((item) => {...item, '_kind': 'فيلم'}),
      ...widget.content.characters.map((item) => {...item, '_kind': 'شخصية'}),
      ...widget.content.manga.map((item) => {...item, '_kind': 'مانجا'}),
    ];
    final q = _query.trim().toLowerCase();
    final results = q.isEmpty
        ? <Map<String, dynamic>>[]
        : entries.where((item) {
            final searchable = [
              item['title'],
              item['nameAr'],
              item['nameEn'],
              item['aliasAr'],
              item['arc'],
              item['arcAr'],
              item['fileNumber'],
            ].whereType<String>().join(' ').toLowerCase();
            return searchable.contains(q);
          }).take(50).toList(growable: false);

    return Column(
      children: [
        Padding(
          padding: const EdgeInsets.fromLTRB(14, 12, 14, 8),
          child: TextField(
            autofocus: false,
            onChanged: (value) => setState(() => _query = value),
            decoration: InputDecoration(
              hintText: 'ابحث عن حلقة أو فيلم أو شخصية أو فصل...',
              prefixIcon: const Icon(Icons.search_rounded),
              suffixIcon: _query.isEmpty
                  ? null
                  : IconButton(onPressed: () => setState(() => _query = ''), icon: const Icon(Icons.close_rounded)),
              filled: true,
              fillColor: const Color(0xFF172642),
              border: OutlineInputBorder(borderRadius: BorderRadius.circular(16), borderSide: BorderSide.none),
            ),
          ),
        ),
        Expanded(
          child: q.isEmpty
              ? const Center(child: Text('اكتب كلمة للبحث داخل المحتوى المستورد.'))
              : results.isEmpty
                  ? const Center(child: Text('لا توجد نتائج مطابقة في المحتوى المتاح.'))
                  : ListView.builder(
                      padding: const EdgeInsets.all(14),
                      itemCount: results.length,
                      itemBuilder: (context, index) {
                        final item = results[index];
                        final title = (item['title'] as String?) ?? (item['nameAr'] as String?) ?? '';
                        final subtitle = (item['_kind'] as String?) ?? '';
                        return Card(
                          margin: const EdgeInsets.only(bottom: 8),
                          child: ListTile(
                            title: Text(title, maxLines: 2, overflow: TextOverflow.ellipsis),
                            subtitle: Text(subtitle),
                            trailing: _FavoriteButton(contentId: (item['id'] as String?) ?? ''),
                          ),
                        );
                      },
                    ),
        ),
      ],
    );
  }
}

class _TriviaCard extends StatefulWidget {
  const _TriviaCard({required this.item});
  final Map<String, dynamic> item;

  @override
  State<_TriviaCard> createState() => _TriviaCardState();
}

class _TriviaCardState extends State<_TriviaCard> {
  int? _selected;
  bool _submitted = false;

  @override
  Widget build(BuildContext context) {
    final options = (widget.item['optionsAr'] as List<dynamic>? ?? const []).whereType<String>().toList();
    final correct = (widget.item['correctIndex'] as num?)?.toInt() ?? -1;
    final isCorrect = _selected == correct;
    return Card(
      margin: const EdgeInsets.only(bottom: 10),
      child: Padding(
        padding: const EdgeInsets.all(14),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text((widget.item['questionAr'] as String?) ?? '', style: const TextStyle(fontWeight: FontWeight.w800, height: 1.5)),
            const SizedBox(height: 5),
            Text('المستوى: ${_difficulty((widget.item['difficulty'] as String?) ?? '')}', style: const TextStyle(color: Colors.white60, fontSize: 12)),
            const SizedBox(height: 8),
            for (var i = 0; i < options.length; i++)
              RadioListTile<int>(
                value: i,
                groupValue: _selected,
                onChanged: _submitted ? null : (value) => setState(() => _selected = value),
                dense: true,
                contentPadding: EdgeInsets.zero,
                title: Text(options[i]),
              ),
            if (!_submitted)
              Align(
                alignment: Alignment.centerLeft,
                child: FilledButton(
                  onPressed: _selected == null ? null : () => setState(() => _submitted = true),
                  child: const Text('تحقق من الإجابة'),
                ),
              )
            else ...[
              Text(
                isCorrect ? 'إجابة صحيحة!' : 'ليست الإجابة الصحيحة.',
                style: TextStyle(fontWeight: FontWeight.w800, color: isCorrect ? const Color(0xFF61C995) : const Color(0xFFFF9B9B)),
              ),
              if (((widget.item['explanationAr'] as String?) ?? '').isNotEmpty)
                Padding(
                  padding: const EdgeInsets.only(top: 7),
                  child: Text((widget.item['explanationAr'] as String), style: const TextStyle(height: 1.5)),
                ),
              TextButton(
                onPressed: () => setState(() { _selected = null; _submitted = false; }),
                child: const Text('إعادة المحاولة'),
              ),
            ],
          ],
        ),
      ),
    );
  }

  String _difficulty(String value) {
    switch (value) {
      case 'easy': return 'سهل';
      case 'hard': return 'صعب';
      default: return 'متوسط';
    }
  }
}
