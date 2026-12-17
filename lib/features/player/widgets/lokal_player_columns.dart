import 'dart:math' as math;

import 'package:flutter/rendering.dart';
import 'package:flutter/widgets.dart';

import 'package:flick/core/utils/lokal_layout.dart';

/// Shared composition for local, radio and desktop-controlled playback.
/// Landscape puts the stage beside a scrollable control column; portrait
/// retains each player's original vertical ordering and sizing.
class LokalPlayerColumns extends StatelessWidget {
  const LokalPlayerColumns({
    super.key,
    required this.header,
    required this.stage,
    required this.controls,
    this.expandPortraitStage = true,
    this.landscapeHeight,
    this.portraitViewportHeight,
    this.minPortraitStageHeight = 132,
    this.fillCover = false,
    this.preferColumns = false,
  });

  final Widget header, stage, controls;
  final bool expandPortraitStage;
  final double? landscapeHeight;
  final double? portraitViewportHeight;
  final double minPortraitStageHeight;
  final bool fillCover;
  final bool preferColumns;

  @override
  Widget build(BuildContext context) => LayoutBuilder(
    builder: (context, constraints) {
      final wide =
          LokalLayout.isLandscapeTablet(context) && constraints.maxWidth >= 720;
      if (!wide) {
        if (portraitViewportHeight != null) {
          return _PortraitFitColumn(
            viewportHeight: portraitViewportHeight!,
            minStageHeight: minPortraitStageHeight,
            children: [header, stage, controls],
          );
        }
        return Column(
          mainAxisSize: expandPortraitStage
              ? MainAxisSize.max
              : MainAxisSize.min,
          children: [
            header,
            if (expandPortraitStage) Expanded(child: stage) else stage,
            controls,
          ],
        );
      }
      return SizedBox(
        height: landscapeHeight,
        child: Column(
          children: [
            header,
            Expanded(
              child: Row(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  Expanded(
                    flex: 6,
                    child: Padding(
                      padding: fillCover
                          ? const EdgeInsets.only(right: 24)
                          : const EdgeInsets.fromLTRB(16, 8, 28, 20),
                      child: _pane(context, stage),
                    ),
                  ),
                  Expanded(
                    flex: 5,
                    child: _pane(
                      context,
                      Center(
                        child: SingleChildScrollView(
                          padding: const EdgeInsets.fromLTRB(12, 24, 16, 24),
                          child: controls,
                        ),
                      ),
                    ),
                  ),
                ],
              ),
            ),
          ],
        ),
      );
    },
  );

  Widget _pane(BuildContext context, Widget child) => LayoutBuilder(
    builder: (context, constraints) => LokalContentScope(
      tablet: true,
      child: MediaQuery(
        data: MediaQuery.of(context).copyWith(size: constraints.biggest),
        child: child,
      ),
    ),
  );
}

/// Metadata belongs with the transport in either tablet artwork mode. Short
/// windows tighten the rhythm; the containing column remains scrollable.
class LokalPlayerControls extends StatelessWidget {
  const LokalPlayerControls({
    super.key,
    required this.heading,
    required this.identity,
    required this.timeline,
    required this.transport,
    required this.options,
    required this.footer,
    required this.compact,
  });
  final Widget heading, identity, timeline, transport, options, footer;
  final bool compact;

  @override
  Widget build(BuildContext context) => Column(
    mainAxisSize: MainAxisSize.min,
    crossAxisAlignment: CrossAxisAlignment.stretch,
    children: [
      heading,
      SizedBox(height: compact ? 12 : 20),
      identity,
      SizedBox(height: compact ? 16 : 24),
      timeline,
      SizedBox(height: compact ? 16 : 24),
      transport,
      SizedBox(height: compact ? 16 : 24),
      options,
      SizedBox(height: compact ? 12 : 20),
      footer,
    ],
  );
}

/// Lays out `[header, stage, controls]` vertically so the entire player fits
/// inside [viewportHeight] without scrolling whenever `header + controls +
/// minStageHeight <= viewportHeight`. Only when the screen is genuinely too
/// short (or accessibility text scale pushes controls taller) does the column
/// exceed [viewportHeight] so an enclosing scroll view can take over.
class _PortraitFitColumn extends MultiChildRenderObjectWidget {
  const _PortraitFitColumn({
    required this.viewportHeight,
    required this.minStageHeight,
    required super.children,
  });

  final double viewportHeight;
  final double minStageHeight;

  @override
  _RenderPortraitFitColumn createRenderObject(BuildContext context) =>
      _RenderPortraitFitColumn(viewportHeight, minStageHeight);

  @override
  void updateRenderObject(
    BuildContext context,
    _RenderPortraitFitColumn renderObject,
  ) {
    renderObject
      ..viewportHeight = viewportHeight
      ..minStageHeight = minStageHeight;
  }
}

class _PortraitFitParentData extends ContainerBoxParentData<RenderBox> {}

class _RenderPortraitFitColumn extends RenderBox
    with
        ContainerRenderObjectMixin<RenderBox, _PortraitFitParentData>,
        RenderBoxContainerDefaultsMixin<RenderBox, _PortraitFitParentData> {
  _RenderPortraitFitColumn(this._viewportHeight, this._minStageHeight);

  double _viewportHeight;
  double get viewportHeight => _viewportHeight;
  set viewportHeight(double value) {
    if (_viewportHeight == value) return;
    _viewportHeight = value;
    markNeedsLayout();
  }

  double _minStageHeight;
  double get minStageHeight => _minStageHeight;
  set minStageHeight(double value) {
    if (_minStageHeight == value) return;
    _minStageHeight = value;
    markNeedsLayout();
  }

  @override
  void setupParentData(RenderBox child) {
    if (child.parentData is! _PortraitFitParentData) {
      child.parentData = _PortraitFitParentData();
    }
  }

  @override
  double computeMinIntrinsicWidth(double height) {
    var width = 0.0;
    var child = firstChild;
    while (child != null) {
      width = math.max(width, child.getMinIntrinsicWidth(height));
      child = childAfter(child);
    }
    return width;
  }

  @override
  double computeMaxIntrinsicWidth(double height) {
    var width = 0.0;
    var child = firstChild;
    while (child != null) {
      width = math.max(width, child.getMaxIntrinsicWidth(height));
      child = childAfter(child);
    }
    return width;
  }

  @override
  double computeMinIntrinsicHeight(double width) {
    final header = firstChild;
    final stage = header == null ? null : childAfter(header);
    final controls = stage == null ? null : childAfter(stage);
    if (header == null || stage == null || controls == null) return 0;
    final fixed =
        header.getMinIntrinsicHeight(width) +
        controls.getMinIntrinsicHeight(width);
    return math.max(_viewportHeight, fixed + _minStageHeight);
  }

  @override
  double computeMaxIntrinsicHeight(double width) =>
      computeMinIntrinsicHeight(width);

  @override
  void performLayout() {
    final maxWidth = constraints.maxWidth;
    final header = firstChild;
    final stage = header == null ? null : childAfter(header);
    final controls = stage == null ? null : childAfter(stage);
    if (header == null || stage == null || controls == null) {
      size = constraints.smallest;
      return;
    }

    final childConstraints = BoxConstraints(maxWidth: maxWidth);
    header.layout(childConstraints, parentUsesSize: true);
    controls.layout(childConstraints, parentUsesSize: true);

    final remaining =
        _viewportHeight - header.size.height - controls.size.height;
    final stageHeight = math.max(_minStageHeight, remaining);
    stage.layout(
      BoxConstraints.tightFor(width: maxWidth, height: stageHeight),
      parentUsesSize: true,
    );

    (header.parentData! as _PortraitFitParentData).offset = Offset.zero;
    (stage.parentData! as _PortraitFitParentData).offset = Offset(
      0,
      header.size.height,
    );
    (controls.parentData! as _PortraitFitParentData).offset = Offset(
      0,
      header.size.height + stage.size.height,
    );

    final totalHeight =
        header.size.height + stage.size.height + controls.size.height;
    size = constraints.constrain(Size(maxWidth, totalHeight));
  }

  @override
  bool hitTestChildren(BoxHitTestResult result, {required Offset position}) =>
      defaultHitTestChildren(result, position: position);

  @override
  void paint(PaintingContext context, Offset offset) =>
      defaultPaint(context, offset);
}

