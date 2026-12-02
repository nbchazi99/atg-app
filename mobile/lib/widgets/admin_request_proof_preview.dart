import 'package:flutter/material.dart';

import '../app_state.dart';
import '../theme.dart';

/// A tappable proof thumbnail for admin request cards. Tapping opens the
/// uploaded image in a zoomable viewer for transaction verification.
class AdminRequestProofPreview extends StatelessWidget {
  const AdminRequestProofPreview({super.key, required this.imageUrl});

  final String imageUrl;

  @override
  Widget build(BuildContext context) {
    final url = imageUrl.trim();
    if (url.isEmpty) return const SizedBox.shrink();

    return Padding(
      padding: const EdgeInsets.only(top: 12),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(
            'PAYMENT PROOF',
            style: AtgText.labelMuted.copyWith(letterSpacing: 1),
          ),
          const SizedBox(height: 7),
          Semantics(
            button: true,
            label: 'Open uploaded payment screenshot',
            child: InkWell(
              onTap: () => _openViewer(context, url),
              borderRadius: BorderRadius.circular(12),
              child: ClipRRect(
                borderRadius: BorderRadius.circular(12),
                child: Image.network(
                  mediaUrl(url),
                  width: 156,
                  height: 112,
                  fit: BoxFit.cover,
                  loadingBuilder: (context, child, progress) {
                    if (progress == null) return child;
                    return Container(
                      width: 156,
                      height: 112,
                      color: AtgColors.surfaceAlt,
                      alignment: Alignment.center,
                      child: const SizedBox(
                        width: 22,
                        height: 22,
                        child: CircularProgressIndicator(strokeWidth: 2),
                      ),
                    );
                  },
                  errorBuilder: (context, error, stackTrace) => Container(
                    width: 156,
                    height: 112,
                    color: AtgColors.surfaceAlt,
                    alignment: Alignment.center,
                    child: Column(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        Icon(Icons.broken_image_outlined, color: AtgColors.muted),
                        const SizedBox(height: 4),
                        Text('Could not load proof', style: AtgText.tiny),
                      ],
                    ),
                  ),
                ),
              ),
            ),
          ),
          const SizedBox(height: 4),
          Text('Tap screenshot to inspect', style: AtgText.tiny),
        ],
      ),
    );
  }

  Future<void> _openViewer(BuildContext context, String url) async {
    await showDialog<void>(
      context: context,
      barrierColor: Colors.black87,
      builder: (dialogContext) => Dialog.fullscreen(
        backgroundColor: Colors.black,
        child: Stack(
          children: [
            Positioned.fill(
              child: InteractiveViewer(
                minScale: 0.7,
                maxScale: 5,
                child: Center(
                  child: Image.network(
                    mediaUrl(url),
                    fit: BoxFit.contain,
                    errorBuilder: (context, error, stackTrace) => const Padding(
                      padding: EdgeInsets.all(24),
                      child: Text(
                        'The payment screenshot could not be loaded.',
                        textAlign: TextAlign.center,
                        style: TextStyle(color: Colors.white),
                      ),
                    ),
                  ),
                ),
              ),
            ),
            SafeArea(
              child: Align(
                alignment: Alignment.topRight,
                child: IconButton(
                  tooltip: 'Close screenshot',
                  onPressed: () => Navigator.of(dialogContext).pop(),
                  icon: const Icon(Icons.close_rounded, color: Colors.white),
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}
