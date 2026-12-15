import 'dart:io';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:flick/core/theme/app_theme.dart';
import 'package:flick/core/theme/lokal_theme.dart';
import 'package:flick/core/theme/lokal_tokens.dart';

void main() {
  test('Cal Sans Variable Full asset and OFL license are bundled', () {
    expect(File('assets/fonts/CalSansVF.ttf').existsSync(), isTrue);
    expect(File('assets/fonts/CalSans-OFL.txt').existsSync(), isTrue);
    final pubspec = File('pubspec.yaml').readAsStringSync();
    expect(pubspec, contains('family: CalSans'));
    expect(pubspec, contains('assets/fonts/CalSansVF.ttf'));
    expect(pubspec, contains('assets/fonts/CalSans-OFL.txt'));
    expect(pubspec, isNot(contains('family: DMSans')));
    expect(pubspec, isNot(contains('family: GoogleSansFlex')));
  });

  test('AppTheme and LokalTheme apply CalSans with optical sizing and CJK fallback', () {
    expect(LokalTheme.sans, 'CalSans');
    expect(LokalTheme.mono, 'DMMono');

    final dark = AppTheme.darkTheme;
    expect(dark.textTheme.bodyMedium?.fontFamily, 'CalSans');
    expect(dark.textTheme.headlineLarge?.fontFamily, 'CalSans');
    expect(
      dark.textTheme.bodyMedium?.fontVariations?.any((v) => v.axis == 'opsz'),
      isTrue,
    );
    expect(
      dark.textTheme.bodyMedium?.fontFamilyFallback,
      contains('NotoSansSC'),
    );

    final lokal = LokalTheme.build(LokalTokens.resolve(LokalThemeId.dark));
    expect(lokal.textTheme.bodyMedium?.fontFamily, 'CalSans');
    expect(lokal.textTheme.displayLarge?.fontFamily, 'CalSans');
    expect(
      lokal.textTheme.displayLarge?.fontVariations?.any((v) => v.axis == 'opsz'),
      isTrue,
    );
    expect(lokal.popupMenuTheme.textStyle?.fontFamily, 'CalSans');
    expect(lokal.dropdownMenuTheme.textStyle?.fontFamily, 'CalSans');
  });
}
