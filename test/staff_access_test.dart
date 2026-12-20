import 'package:flutter_test/flutter_test.dart';
import 'package:the_little_detective/models/staff_access.dart';

void main() {
  group('StaffAccess', () {
    test('owner has all administrative capabilities', () {
      final staff = StaffAccess.fromMap('verified-user', {
        'uid': 'verified-user',
        'role': 'owner',
        'active': true,
      });

      expect(staff.canManageStaff, isTrue);
      expect(staff.canManagePlatformConfig, isTrue);
      expect(staff.canManageCatalog, isTrue);
      expect(staff.canModerateCommunity, isTrue);
    });

    test('editor cannot manage staff or platform config', () {
      final staff = StaffAccess.fromMap('editor-1', {
        'uid': 'editor-1',
        'role': 'editor',
        'active': true,
      });

      expect(staff.canManageStaff, isFalse);
      expect(staff.canManagePlatformConfig, isFalse);
      expect(staff.canManageCatalog, isTrue);
      expect(staff.canModerateCommunity, isFalse);
    });

    test('inactive staff has no capabilities', () {
      final staff = StaffAccess.fromMap('mod-1', {
        'uid': 'mod-1',
        'role': 'moderator',
        'active': false,
      });

      expect(staff.canManageStaff, isFalse);
      expect(staff.canManagePlatformConfig, isFalse);
      expect(staff.canManageCatalog, isFalse);
      expect(staff.canModerateCommunity, isFalse);
    });

    test('rejects mismatched identity and unknown roles', () {
      expect(
        () => StaffAccess.fromMap('verified-user', {
          'uid': 'different-user',
          'role': 'owner',
          'active': true,
        }),
        throwsFormatException,
      );
      expect(
        () => StaffAccess.fromMap('verified-user', {
          'uid': 'verified-user',
          'role': 'superuser',
          'active': true,
        }),
        throwsFormatException,
      );
    });
  });
}
