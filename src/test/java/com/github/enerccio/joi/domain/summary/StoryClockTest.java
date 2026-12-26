package com.github.enerccio.joi.domain.summary;

import com.github.enerccio.joi.domain.collections.SummaryType;
import com.github.enerccio.joi.domain.summary.SummaryDays.Span;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

/** How a time is said: on the calendar, and in days counted from the start of a story. */
class StoryClockTest {

    private static final LocalTime BOUNDARY = LocalTime.of(4, 0);
    private final SummaryDays calendar = new SummaryDays(BOUNDARY, ZoneOffset.UTC);
    /** Day 1 is Friday, 2026-11-20. */
    private final SummaryDays story = new SummaryDays(BOUNDARY, ZoneOffset.UTC, new RelativeClock(LocalDate.of(2026, 11, 20)));

    private static Instant at(String text) {
        return Instant.parse(text);
    }

    private static String period(SummaryDays days, SummaryType type, String moment) {
        Span span = days.spanOf(type, at(moment));
        return new SummaryText(days).period(type, false, span.from(), span.to());
    }

    @Test
    void theCalendarSaysDates() {
        SummaryText text = new SummaryText(calendar);
        assertThat(text.moment(at("2026-11-17T15:05:00Z"))).isEqualTo("Tuesday, November 17, 2026, 3:05 PM");
        // after midnight it is the date of the calendar
        assertThat(text.moment(at("2026-11-18T01:00:00Z"))).isEqualTo("Wednesday, November 18, 2026, 1:00 AM");
        assertThat(text.span(at("2026-11-17T15:05:00Z"), at("2026-11-17T16:00:00Z"))).isEqualTo("Tuesday, November 17, 2026, 3:05 PM to 4:00 PM");
        assertThat(period(calendar, SummaryType.DAY, "2026-11-17T15:05:00Z")).isEqualTo("Tuesday, November 17, 2026");
        assertThat(period(calendar, SummaryType.WEEK, "2026-11-17T15:05:00Z")).isEqualTo("November 16 to November 22, 2026");
        assertThat(period(calendar, SummaryType.MONTH, "2026-11-17T15:05:00Z")).isEqualTo("November 2026");
        assertThat(period(calendar, SummaryType.YEAR, "2026-11-17T15:05:00Z")).isEqualTo("2026");
    }

    @Test
    void aStorySaysDaysOfItsOwn() {
        SummaryText text = new SummaryText(story);
        assertThat(text.moment(at("2026-11-20T04:00:00Z"))).isEqualTo("Day 1, 04:00");
        assertThat(text.moment(at("2026-12-01T14:20:00Z"))).isEqualTo("Day 12, 14:20");
        // the small hours belong to the day before, and say so
        assertThat(text.moment(at("2026-12-02T01:10:00Z"))).isEqualTo("Day 12, after midnight, 01:10");
        assertThat(text.span(at("2026-12-01T14:20:00Z"), at("2026-12-01T15:00:00Z"))).isEqualTo("Day 12, 14:20 to 15:00");
        assertThat(text.span(at("2026-12-01T14:20:00Z"), at("2026-12-03T15:00:00Z"))).isEqualTo("Day 12, 14:20 to Day 14, 15:00");
        assertThat(period(story, SummaryType.DAY, "2026-12-01T14:20:00Z")).isEqualTo("Day 12");
        assertThat(period(story, SummaryType.WEEK, "2026-12-01T14:20:00Z")).isEqualTo("Days 8 to 14");
        assertThat(period(story, SummaryType.MONTH, "2026-12-01T14:20:00Z")).isEqualTo("Days 1 to 30");
        assertThat(period(story, SummaryType.YEAR, "2026-12-01T14:20:00Z")).isEqualTo("Days 1 to 360");
    }

    @Test
    void theBlocksOfAStoryFollowEachOther() {
        Span week = story.spanOf(SummaryType.WEEK, at("2026-11-27T10:00:00Z"));
        assertThat(week.from()).isEqualTo(at("2026-11-27T04:00:00Z"));
        assertThat(week.to()).isEqualTo(at("2026-12-04T04:00:00Z"));
        assertThat(story.next(week).from()).isEqualTo(week.to());
        assertThat(period(story, SummaryType.MONTH, "2026-12-20T10:00:00Z")).isEqualTo("Days 31 to 60");
        assertThat(period(story, SummaryType.YEAR, "2027-11-15T10:00:00Z")).isEqualTo("Days 361 to 720");
        // before the first day: still one block after the other
        assertThat(period(story, SummaryType.WEEK, "2026-11-19T10:00:00Z")).isEqualTo("Days -6 to 0");
    }
}
