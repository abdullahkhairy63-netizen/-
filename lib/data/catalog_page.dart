class CatalogPage<T, C> {
  const CatalogPage({
    required this.items,
    required this.nextCursor,
    required this.hasMore,
  });

  final List<T> items;
  final C? nextCursor;
  final bool hasMore;
}
