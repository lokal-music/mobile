import 'dart:io';

import 'package:flutter/widgets.dart';
import 'package:share_plus/share_plus.dart';

/// Computes a non-empty global anchor rectangle for Apple share sheets.
///
/// Captures the widget's [RenderBox] bounds when available, falling back to the
/// viewport center on iOS when the caller no longer has a sized render box.
Rect? sharePositionOriginForContext(BuildContext? context) {
  if (context == null || !context.mounted) return null;
  final renderObject = context.findRenderObject();
  if (renderObject is RenderBox &&
      renderObject.hasSize &&
      renderObject.size.width > 0 &&
      renderObject.size.height > 0) {
    final origin = renderObject.localToGlobal(Offset.zero);
    if (origin.dx.isFinite && origin.dy.isFinite) {
      return origin & renderObject.size;
    }
  }
  if (Platform.isIOS) {
    final size = MediaQuery.maybeSizeOf(context);
    if (size != null && size.width > 0 && size.height > 0) {
      return Rect.fromLTWH(size.width / 2, size.height / 2, 1, 1);
    }
  }
  return null;
}

/// Invokes the platform share sheet with a safe anchor rectangle on Apple
/// platforms. Callers that dismiss a sheet or dialog first should capture
/// [origin] via [sharePositionOriginForContext] before popping.
Future<ShareResult> shareWithContext(
  BuildContext? context, {
  String? text,
  String? subject,
  String? title,
  Uri? uri,
  List<XFile>? files,
  List<String>? fileNameOverrides,
  Rect? origin,
}) {
  final resolvedOrigin = origin ?? sharePositionOriginForContext(context);
  return SharePlus.instance.share(
    ShareParams(
      text: text,
      subject: subject,
      title: title,
      uri: uri,
      files: files,
      fileNameOverrides: fileNameOverrides,
      sharePositionOrigin: resolvedOrigin,
    ),
  );
}
