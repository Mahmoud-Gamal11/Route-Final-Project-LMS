package com.route.lms.submission.service;

import com.route.lms.assignment.entity.Assignment;
import com.route.lms.assignment.entity.LatePolicy;
import com.route.lms.submission.entity.Submission;
import com.route.lms.submission.entity.SubmissionStatus;
import com.route.lms.user.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GradeCalculatorTest {

    private GradeCalculator gradeCalculator;
    private User student1;
    private User student2;

    @BeforeEach
    void setUp() {
        gradeCalculator = new GradeCalculator();
        student1 = user(1L);
        student2 = user(2L);
    }

    @Test
    void noAssignmentsReturnsZeroWithScaleTwo() {
        BigDecimal grade = gradeCalculator.calculateFinalGrade(1L, List.of(), List.of());

        assertThat(grade).isEqualByComparingTo("0.00");
        assertThat(grade.scale()).isEqualTo(2);
    }

    @Test
    void allAssignmentsGradedReturnsExactPercentage() {
        Assignment a1 = assignment(1L, 100);
        Assignment a2 = assignment(2L, 50);
        Submission s1 = gradedSubmission(a1, student1, "80.00", "80.00", false);
        Submission s2 = gradedSubmission(a2, student1, "40.00", "40.00", false);

        BigDecimal grade = gradeCalculator.calculateFinalGrade(1L, List.of(a1, a2), List.of(s1, s2));

        assertThat(grade).isEqualByComparingTo("80.00");
        assertThat(grade.scale()).isEqualTo(2);
    }

    @Test
    void missingSubmissionCountsAsZeroInNumeratorWhileKeepingMaxScoreInDenominator() {
        Assignment a1 = assignment(1L, 100);
        Assignment a2 = assignment(2L, 50);
        Submission s1 = gradedSubmission(a1, student1, "80.00", "80.00", false);

        BigDecimal grade = gradeCalculator.calculateFinalGrade(1L, List.of(a1, a2), List.of(s1));

        // 80 / 150 * 100 = 53.333... -> 53.33
        assertThat(grade).isEqualByComparingTo("53.33");
        assertThat(grade.scale()).isEqualTo(2);
    }

    @Test
    void unreviewedSubmissionWithSubmittedStatusCountsAsZero() {
        Assignment a1 = assignment(1L, 100);
        Assignment a2 = assignment(2L, 100);
        Submission unreviewed = submittedSubmission(a1, student1);
        Submission graded = gradedSubmission(a2, student1, "80.00", "80.00", false);

        BigDecimal grade = gradeCalculator.calculateFinalGrade(1L, List.of(a1, a2), List.of(unreviewed, graded));

        // (0 + 80) / 200 * 100 = 40.00
        assertThat(grade).isEqualByComparingTo("40.00");
        assertThat(grade.scale()).isEqualTo(2);
    }

    @Test
    void lateSubmissionUsesFinalScoreNotOriginalScore() {
        Assignment a1 = assignment(1L, 100);
        Submission late = gradedSubmission(a1, student1, "100.00", "80.00", true);

        BigDecimal grade = gradeCalculator.calculateFinalGrade(1L, List.of(a1), List.of(late));

        assertThat(grade).isEqualByComparingTo("80.00");
        assertThat(grade.scale()).isEqualTo(2);
    }

    @Test
    void halfUpRoundingAppliesAtThirdDecimalDigit() {
        Assignment a1 = assignment(1L, 300);
        Submission s1 = gradedSubmission(a1, student1, "200.00", "200.00", false);

        BigDecimal grade = gradeCalculator.calculateFinalGrade(1L, List.of(a1), List.of(s1));

        // 200 / 300 * 100 = 66.666... -> 66.67
        assertThat(grade).isEqualByComparingTo("66.67");
        assertThat(grade.scale()).isEqualTo(2);
    }

    @Test
    void halfUpRoundingRoundsExactHalfUp() {
        Assignment a1 = assignment(1L, 800);
        Submission s1 = gradedSubmission(a1, student1, "1.00", "1.00", false);

        BigDecimal grade = gradeCalculator.calculateFinalGrade(1L, List.of(a1), List.of(s1));

        // 1 / 800 * 100 = 0.125 -> 0.13 under HALF_UP
        assertThat(grade).isEqualByComparingTo("0.13");
        assertThat(grade.scale()).isEqualTo(2);
    }

    @Test
    void scaleIsAlwaysTwoForWholeAndSingleDecimalResults() {
        Assignment a1 = assignment(1L, 200);
        Submission s1 = gradedSubmission(a1, student1, "151.00", "151.00", false);

        BigDecimal grade = gradeCalculator.calculateFinalGrade(1L, List.of(a1), List.of(s1));

        // 151 / 200 * 100 = 75.50
        assertThat(grade).isEqualByComparingTo("75.50");
        assertThat(grade.toPlainString()).isEqualTo("75.50");
        assertThat(grade.scale()).isEqualTo(2);
    }

    @Test
    void weightedCalculationUsesSumOfDifferentMaxScores() {
        Assignment a1 = assignment(1L, 100);
        Assignment a2 = assignment(2L, 50);
        Assignment a3 = assignment(3L, 50);
        Submission s1 = gradedSubmission(a1, student1, "80.00", "80.00", false);
        Submission s3 = gradedSubmission(a3, student1, "40.00", "40.00", false);

        BigDecimal grade = gradeCalculator.calculateFinalGrade(1L, List.of(a1, a2, a3), List.of(s1, s3));

        // (80 + 0 + 40) / (100 + 50 + 50) * 100 = 60.00
        assertThat(grade).isEqualByComparingTo("60.00");
        assertThat(grade.scale()).isEqualTo(2);
    }

    @Test
    void studentSpecificCalculationIgnoresOtherStudentsSubmissions() {
        Assignment a1 = assignment(1L, 100);
        Assignment a2 = assignment(2L, 100);
        Submission student1Sub = gradedSubmission(a1, student1, "90.00", "90.00", false);
        Submission student2Sub1 = gradedSubmission(a1, student2, "10.00", "10.00", false);
        Submission student2Sub2 = gradedSubmission(a2, student2, "100.00", "100.00", false);

        BigDecimal grade = gradeCalculator.calculateFinalGrade(
                1L,
                List.of(a1, a2),
                List.of(student1Sub, student2Sub1, student2Sub2)
        );

        // Only student1's 90 counts: (90 + 0) / 200 * 100 = 45.00
        assertThat(grade).isEqualByComparingTo("45.00");
        assertThat(grade.scale()).isEqualTo(2);
    }

    @Test
    void decimalScorePrecisionIsPreserved() {
        Assignment a1 = assignment(1L, 100);
        Assignment a2 = assignment(2L, 100);
        Submission s1 = gradedSubmission(a1, student1, "87.35", "87.35", false);
        Submission s2 = gradedSubmission(a2, student1, "92.40", "92.40", false);

        BigDecimal grade = gradeCalculator.calculateFinalGrade(1L, List.of(a1, a2), List.of(s1, s2));

        // (87.35 + 92.40) / 200 * 100 = 179.75 / 2 = 89.875 -> 89.88
        assertThat(grade).isEqualByComparingTo("89.88");
        assertThat(grade.scale()).isEqualTo(2);
    }

    @Test
    void invalidDomainInputsThrowIllegalArgumentException() {
        Assignment negativeMax = assignment(1L, -10);
        Assignment valid = assignment(2L, 100);
        Submission negativeFinal = gradedSubmission(valid, student1, "10.00", "-5.00", false);
        Submission exceedsMax = gradedSubmission(valid, student1, "120.00", "120.00", false);

        assertThatThrownBy(() -> gradeCalculator.calculateFinalGrade(null, List.of(valid), List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> gradeCalculator.calculateFinalGrade(1L, List.of(negativeMax), List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> gradeCalculator.calculateFinalGrade(1L, List.of(valid), List.of(negativeFinal)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> gradeCalculator.calculateFinalGrade(1L, List.of(valid), List.of(exceedsMax)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void nullStudentIdThrowsIllegalArgumentException() {
        Assignment a1 = assignment(1L, 100);

        assertThatThrownBy(() -> gradeCalculator.calculateFinalGrade(null, List.of(a1), List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void nullCohortAssignmentsThrowsIllegalArgumentException() {
        assertThatThrownBy(() -> gradeCalculator.calculateFinalGrade(1L, null, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void emptyCohortAssignmentsReturnsZeroWithScaleTwo() {
        BigDecimal grade = gradeCalculator.calculateFinalGrade(1L, List.of(), List.of());

        assertThat(grade).isEqualByComparingTo(new BigDecimal("0.00"));
        assertThat(grade.scale()).isEqualTo(2);
    }

    @Test
    void nullSubmissionsThrowsIllegalArgumentException() {
        Assignment a1 = assignment(1L, 100);

        assertThatThrownBy(() -> gradeCalculator.calculateFinalGrade(1L, List.of(a1), null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void emptySubmissionsIsAcceptedAndCountsAllAssignmentsAsZero() {
        Assignment a1 = assignment(1L, 100);
        Assignment a2 = assignment(2L, 50);

        BigDecimal grade = gradeCalculator.calculateFinalGrade(1L, List.of(a1, a2), List.of());

        assertThat(grade).isEqualByComparingTo(new BigDecimal("0.00"));
        assertThat(grade.scale()).isEqualTo(2);
    }

    @Test
    void largeNumber10LongMaxScoresCalculateAccuratelyWithoutOverflow() {
        Assignment a1 = assignment(1L, 9_999_999_999L);
        Submission full = gradedSubmission(a1, student1, "9999999999.00", "9999999999.00", false);
        Submission half = gradedSubmission(a1, student2, "4999999999.50", "4999999999.50", false);

        assertThat(gradeCalculator.calculateFinalGrade(1L, List.of(a1), List.of(full)))
                .isEqualByComparingTo("100.00");
        assertThat(gradeCalculator.calculateFinalGrade(2L, List.of(a1), List.of(half)))
                .isEqualByComparingTo("50.00");
    }

    private static User user(Long id) {
        User u = new User();
        u.setId(id);
        return u;
    }

    private static Assignment assignment(Long id, long maxScore) {
        Assignment a = new Assignment();
        a.setId(id);
        a.setTitle("Assignment " + id);
        a.setMaxScore(maxScore);
        a.setLatePolicy(LatePolicy.FIXED_PENALTY);
        return a;
    }

    private static Submission gradedSubmission(
            Assignment assignment,
            User student,
            String score,
            String finalScore,
            boolean late
    ) {
        Submission s = new Submission();
        s.setAssignment(assignment);
        s.setStudent(student);
        s.setScore(new BigDecimal(score));
        s.setFinalScore(new BigDecimal(finalScore));
        s.setLate(late);
        s.setStatus(SubmissionStatus.GRADED);
        return s;
    }

    private static Submission submittedSubmission(Assignment assignment, User student) {
        Submission s = new Submission();
        s.setAssignment(assignment);
        s.setStudent(student);
        s.setLate(false);
        s.setStatus(SubmissionStatus.SUBMITTED);
        return s;
    }
}
