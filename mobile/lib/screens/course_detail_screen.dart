import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';

import '../api.dart';
import '../apple_iap.dart';
import '../app_state.dart';
import '../format.dart';
import '../linked_text.dart';
import '../models.dart';
import '../realtime.dart';
import '../responsive.dart';
import '../theme.dart';
import '../widgets.dart';
import '../widgets/academy_discussion.dart';
import 'lesson_screen.dart';
import 'payment_checkout_screen.dart';

class CourseDetailScreen extends StatefulWidget {
  const CourseDetailScreen({super.key, required this.courseId});

  final int courseId;

  @override
  State<CourseDetailScreen> createState() => _CourseDetailScreenState();
}

class _CourseDetailScreenState extends State<CourseDetailScreen> {
  CourseDetail? _detail;
  bool _loading = true;
  bool _buying = false;
  String? _storePrice;
  String? _error;
  VoidCallback? _unbind;

  @override
  void initState() {
    super.initState();
    _load();
    _unbind = realtime.bind({AtgScope.courses}, _load);
  }

  @override
  void dispose() {
    _unbind?.call();
    super.dispose();
  }

  Future<void> _load() async {
    try {
      final detail = await api.course(widget.courseId);
      if (!mounted) return;
      setState(() {
        _detail = detail;
        _loading = false;
        _error = null;
      });
      if (defaultTargetPlatform == TargetPlatform.iOS && detail.course.price > 0) {
        try {
          final storeProduct = await AppleIap.instance.product(
            AppleIap.instance.courseProductId(detail.course.id),
          );
          if (mounted) setState(() => _storePrice = storeProduct?.price);
        } on ApiException {
          if (mounted) setState(() => _storePrice = null);
        }
      }
    } on ApiException catch (e) {
      if (!mounted) return;
      setState(() {
        _loading = false;
        _error = e.message;
      });
    }
  }

  Future<void> _buy(Course course) async {
    if (_buying) return;
    setState(() => _buying = true);
    try {
      final paid = defaultTargetPlatform == TargetPlatform.iOS
          ? await AppleIap.instance.purchase(
              AppleIap.instance.courseProductId(course.id),
              api,
            )
          : await Navigator.of(context).push<bool>(
              MaterialPageRoute(
                builder: (_) => PaymentCheckoutScreen(
                  type: 'COURSE',
                  courseId: course.id,
                  serviceName: course.title,
                  amount: course.price,
                  prefillPhone: session.phone,
                ),
              ),
            );
      if (!mounted) return;
      setState(() => _buying = false);
      if (paid == true) {
        showToast(context, 'Payment confirmed — ${course.title} unlocked');
        await _load();
      }
    } on ApiException catch (e) {
      if (!mounted) return;
      setState(() => _buying = false);
      showMessage(context, 'Could not start checkout', e.message);
    } finally {
      if (mounted && _buying) setState(() => _buying = false);
    }
  }

  Future<void> _enrollFree(Course course) async {
    if (_buying) return;
    setState(() => _buying = true);
    try {
      await api.enrollInFreeCourse(course.id);
      if (!mounted) return;
      setState(() => _buying = false);
      showToast(context, 'Enrolled in ${course.title}');
      await _load();
    } on ApiException catch (e) {
      if (!mounted) return;
      setState(() => _buying = false);
      showMessage(context, 'Could not enroll in the course', e.message);
    }
  }

  Future<void> _openLesson(Lesson lesson, bool completed) async {
    final detail = _detail;
    if (detail == null) return;
    if (!detail.enrolled) {
      showToast(context, 'Start this course to unlock the lessons');
      return;
    }
    await Navigator.of(context).push(
      MaterialPageRoute(
        builder: (_) => LessonScreen(
          courseId: detail.course.id,
          lesson: lesson,
          completed: completed,
        ),
      ),
    );
    if (mounted) await _load();
  }

  @override
  Widget build(BuildContext context) {
    final detail = _detail;

    return Scaffold(
      backgroundColor: Theme.of(context).scaffoldBackgroundColor,
      body: SafeArea(
        bottom: false,
        child: PageBody(
          maxWidth: 760,
          child: Column(
            children: [
              const DetailHeader(title: 'Course'),
              Expanded(
                child: _loading && detail == null
                    ? const LoadingBlock()
                    : detail == null
                    ? ListView(
                        padding: const EdgeInsets.only(top: 30),
                        children: [
                          EmptyState(
                            title: 'Could not load this course',
                            message: _error ?? 'Try again in a moment.',
                            icon: Icons.cloud_off_outlined,
                          ),
                          Padding(
                            padding: const EdgeInsets.symmetric(horizontal: 24),
                            child: OutlineButton(
                              label: 'Try again',
                              onPressed: _load,
                            ),
                          ),
                        ],
                      )
                    : ListView(
                        padding: const EdgeInsets.fromLTRB(16, 4, 16, 28),
                        children: [
                          _buildIntro(detail),
                          if (detail.enrolled) ...[
                            const SizedBox(height: 14),
                            _buildProgress(detail),
                          ],
                          const SizedBox(height: 22),
                          const SectionLabel('LESSONS'),
                          const SizedBox(height: 10),
                          if (detail.lessons.isEmpty)
                            const EmptyState(
                              title: 'Lessons coming',
                              message: 'The desk is still writing this course.',
                              icon: Icons.menu_book_outlined,
                            )
                          else
                            for (final lesson in detail.lessons)
                              _LessonTile(
                                lesson: lesson,
                                completed: detail.completedLessonIds.contains(
                                  lesson.id,
                                ),
                                onTap: () => _openLesson(
                                  lesson,
                                  detail.completedLessonIds.contains(lesson.id),
                                ),
                              ),
                          if (!detail.enrolled) ...[
                            if (detail.course.price <= 0) ...[
                              const SizedBox(height: 16),
                              PrimaryButton(
                                label: 'Start this free course',
                                loading: _buying,
                                onPressed: () => _enrollFree(detail.course),
                              ),
                            ] else ...[
                              const SizedBox(height: 16),
                              SurfaceCard(
                                padding: const EdgeInsets.all(14),
                                child: Row(
                                  crossAxisAlignment: CrossAxisAlignment.start,
                                  children: [
                                    Icon(
                                      Icons.lock_outline_rounded,
                                      size: 18,
                                      color: AtgColors.gold,
                                    ),
                                    const SizedBox(width: 8),
                                    Expanded(
                                      child: Text(
                                        defaultTargetPlatform == TargetPlatform.iOS
                                            ? 'Pay securely through the App Store. Course access unlocks after Apple confirms your purchase.'
                                            : 'Approve the EcoCash prompt on your phone. The course unlocks automatically after payment is confirmed.',
                                        style: AtgText.small,
                                      ),
                                    ),
                                  ],
                                ),
                              ),
                              const SizedBox(height: 14),
                              PrimaryButton(
                                label:
                                    defaultTargetPlatform == TargetPlatform.iOS
                                        ? 'Buy with App Store${_storePrice == null ? '' : ' · $_storePrice'}'
                                        : 'Buy this course · ${money(detail.course.price)}',
                                loading: _buying,
                                onPressed: () => _buy(detail.course),
                              ),
                            ],
                          ],
                          const SizedBox(height: 22),
                          AcademyDiscussion(
                            courseId: detail.course.id,
                            title: 'Course discussion',
                          ),
                        ],
                      ),
              ),
            ],
          ),
        ),
      ),
    );
  }

  Widget _buildIntro(CourseDetail detail) {
    final course = detail.course;
    return SurfaceCard(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          if (course.imageUrl.isNotEmpty) ...[
            CourseCover(url: course.imageUrl),
            const SizedBox(height: 12),
          ],
          Row(
            children: [
              AtgPill(
                text: course.level.toUpperCase(),
                background: AtgColors.primarySoft,
                foreground: AtgColors.gold,
              ),
              const SizedBox(width: 6),
              AtgPill(text: '${course.lessonsCount} LESSONS'),
              if (detail.enrolled) ...[
                const SizedBox(width: 6),
                AtgPill(
                  text: 'ENROLLED',
                  background: AtgColors.greenBg,
                  foreground: AtgColors.greenText,
                ),
              ],
            ],
          ),
          const SizedBox(height: 12),
          Text(course.title, style: AtgText.pageTitle.copyWith(fontSize: 22)),
          if (course.subtitle.isNotEmpty) ...[
            const SizedBox(height: 4),
            LinkedText(course.subtitle, style: AtgText.body),
          ],
          if (course.description.isNotEmpty) ...[
            const SizedBox(height: 12),
            LinkedText(course.description, style: AtgText.bodySmall),
          ],
          const SizedBox(height: 14),
          Row(
            children: [
              Text(
                course.price <= 0 ? 'Course access' : 'Course price',
                style: AtgText.small,
              ),
              const Spacer(),
              Text(
                course.price <= 0
                    ? 'Free'
                    : defaultTargetPlatform == TargetPlatform.iOS
                    ? (_storePrice ?? 'App Store price')
                    : money(course.price),
                style: TextStyle(
                  fontSize: 20,
                  fontWeight: FontWeight.w800,
                  color: AtgColors.ink,
                ),
              ),
            ],
          ),
        ],
      ),
    );
  }

  Widget _buildProgress(CourseDetail detail) {
    final total = detail.course.lessonsCount;
    final done = detail.completedLessonIds.length;
    final pct = total == 0 ? 0 : ((done * 100) / total).round();
    return SurfaceCard(
      padding: const EdgeInsets.all(15),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text('$done of $total lessons complete', style: AtgText.h3),
          const SizedBox(height: 10),
          ClipRRect(
            borderRadius: BorderRadius.circular(4),
            child: LinearProgressIndicator(
              value: (pct.clamp(0, 100)) / 100,
              minHeight: 7,
              backgroundColor: AtgColors.strokeSoft,
              valueColor: const AlwaysStoppedAnimation<Color>(
                AtgColors.primary,
              ),
            ),
          ),
          const SizedBox(height: 6),
          Text('$pct% complete', style: AtgText.small.copyWith(fontSize: 11.5)),
        ],
      ),
    );
  }
}

class _LessonTile extends StatelessWidget {
  const _LessonTile({
    required this.lesson,
    required this.completed,
    required this.onTap,
  });

  final Lesson lesson;
  final bool completed;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.only(bottom: 10),
      child: SurfaceCard(
        padding: const EdgeInsets.all(13),
        onTap: onTap,
        child: Row(
          children: [
            Container(
              width: 38,
              height: 38,
              alignment: Alignment.center,
              decoration: BoxDecoration(
                color: completed ? AtgColors.greenBg : AtgColors.primarySoft,
                shape: BoxShape.circle,
              ),
              child: completed
                  ? Icon(
                      Icons.check_rounded,
                      size: 18,
                      color: AtgColors.greenText,
                    )
                  : Text(
                      '${lesson.orderIndex + 1}',
                      style: TextStyle(
                        fontSize: 13,
                        fontWeight: FontWeight.w800,
                        color: AtgColors.gold,
                      ),
                    ),
            ),
            const SizedBox(width: 12),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    lesson.title,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: AtgText.h3,
                  ),
                  const SizedBox(height: 2),
                  Text(
                    '${lesson.durationMin} min${completed ? ' · Completed' : ''}',
                    style: AtgText.small.copyWith(
                      fontSize: 11.5,
                      color: completed ? AtgColors.greenText : AtgColors.muted,
                    ),
                  ),
                ],
              ),
            ),
            Icon(Icons.chevron_right_rounded, size: 20, color: AtgColors.muted),
          ],
        ),
      ),
    );
  }
}
