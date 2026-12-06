package com.atg.api.web;

import com.atg.api.model.Course;
import com.atg.api.model.Enrollment;
import com.atg.api.model.Lesson;
import com.atg.api.model.User;
import com.atg.api.realtime.RealtimeHub;
import com.atg.api.repo.CourseRepository;
import com.atg.api.repo.EnrollmentRepository;
import com.atg.api.repo.LessonRepository;
import com.atg.api.repo.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CourseControllerTest {

    private final UserRepository users = mock(UserRepository.class);
    private final CourseRepository courses = mock(CourseRepository.class);
    private final LessonRepository lessons = mock(LessonRepository.class);
    private final EnrollmentRepository enrollments = mock(EnrollmentRepository.class);
    private final User user = new User();
    private CourseController controller;

    @BeforeEach
    void setUp() {
        user.setId(7L);
        user.setEmail("admin@example.com");
        user.setRole(User.Role.ADMIN);
        when(users.findByEmailIgnoreCase(user.getEmail())).thenReturn(Optional.of(user));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user.getEmail(), null, List.of()));
        controller = new CourseController(users, courses, lessons, enrollments, mock(RealtimeHub.class));
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void adminGetsFullLessonsAndEnrolledStateForPaidCourse() {
        Course course = course();
        Lesson lesson = lesson();
        when(courses.findById(3L)).thenReturn(Optional.of(course));
        when(courses.findAll()).thenReturn(List.of(course));
        when(enrollments.findByUserIdAndCourseId(7L, 3L)).thenReturn(Optional.empty());
        when(lessons.findByCourseIdOrderByOrderIndexAsc(3L)).thenReturn(List.of(lesson));

        assertThat(controller.list()).singleElement()
                .satisfies(row -> assertThat(row).containsEntry("enrolled", true));
        Map<String, Object> detail = controller.detail(3L);

        assertThat(detail).containsEntry("enrolled", true);
        assertThat(detail.get("lessons")).isEqualTo(List.of(lesson));
    }

    @Test
    void adminCanEnrollInPaidCourseWithoutPayment() {
        Course course = course();
        when(courses.findById(3L)).thenReturn(Optional.of(course));
        when(enrollments.findByUserIdAndCourseId(7L, 3L)).thenReturn(Optional.empty());
        when(enrollments.save(any(Enrollment.class))).thenAnswer(invocation -> invocation.getArgument(0));

        assertThat(controller.enroll(3L)).containsEntry("enrolled", true);
        verify(enrollments).save(any(Enrollment.class));
    }

    @Test
    void adminCanTrackLessonProgressWithoutPriorEnrollment() {
        Lesson lesson = lesson();
        when(enrollments.findByUserIdAndCourseId(7L, 3L)).thenReturn(Optional.empty());
        when(lessons.findById(5L)).thenReturn(Optional.of(lesson));
        when(enrollments.save(any(Enrollment.class))).thenAnswer(invocation -> invocation.getArgument(0));

        Map<String, Object> result = controller.complete(3L, new Dtos.CompleteReq(5L));

        assertThat(result).containsEntry("completedLessonIds", List.of(5L));
        verify(enrollments).save(any(Enrollment.class));
    }

    @Test
    void regularUserStillGetsOnlyLessonPreviewsAndMustEnroll() {
        user.setRole(User.Role.USER);
        when(courses.findById(3L)).thenReturn(Optional.of(course()));
        when(enrollments.findByUserIdAndCourseId(7L, 3L)).thenReturn(Optional.empty());
        when(lessons.findByCourseIdOrderByOrderIndexAsc(3L)).thenReturn(List.of(lesson()));

        Map<String, Object> detail = controller.detail(3L);
        Lesson preview = (Lesson) ((List<?>) detail.get("lessons")).get(0);

        assertThat(detail).containsEntry("enrolled", false);
        assertThat(preview.getContent()).isNull();
        assertThatThrownBy(() -> controller.complete(3L, new Dtos.CompleteReq(5L)))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Enroll in this course first");
    }

    private static Course course() {
        Course course = new Course();
        course.setId(3L);
        course.setTitle("Advanced Trading");
        course.setPrice(new BigDecimal("25.00"));
        return course;
    }

    private static Lesson lesson() {
        Lesson lesson = new Lesson();
        lesson.setId(5L);
        lesson.setCourseId(3L);
        lesson.setTitle("Risk management");
        lesson.setContent("Full lesson content");
        return lesson;
    }
}
