enum StaffRole { owner, administrator, editor, moderator, viewer }

class StaffAccess {
  const StaffAccess({
    required this.uid,
    required this.role,
    required this.isActive,
  });

  final String uid;
  final StaffRole role;
  final bool isActive;

  bool get canManageStaff => isActive && role == StaffRole.owner;
  bool get canManagePlatformConfig =>
      isActive && (role == StaffRole.owner || role == StaffRole.administrator);
  bool get canManageCatalog =>
      isActive && (role == StaffRole.owner ||
          role == StaffRole.administrator || role == StaffRole.editor);
  bool get canModerateCommunity =>
      isActive && (role == StaffRole.owner ||
          role == StaffRole.administrator || role == StaffRole.moderator);

  factory StaffAccess.fromMap(String verifiedUid, Map<String, dynamic> data) {
    final storedUid = data['uid'];
    if (verifiedUid.isEmpty || storedUid != verifiedUid) {
      throw const FormatException('Staff identity does not match verified account.');
    }

    final roleName = data['role'];
    final role = StaffRole.values.where((item) => item.name == roleName);
    if (role.isEmpty) {
      throw const FormatException('Unknown staff role.');
    }

    return StaffAccess(
      uid: verifiedUid,
      role: role.first,
      isActive: data['active'] == true,
    );
  }
}

/// Client-side UI capability hints only. Firestore rules/server functions must
/// independently enforce every permission; never trust this model as security.
