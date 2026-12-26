package com.github.enerccio.joi.domain.summary;

import com.github.enerccio.joi.domain.collections.SummaryType;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.Locale;

/** Real dates: a week from Monday, a month, a year, and moments such as "Monday, November 17, 2026, 3:05 PM" by the date of the calendar. */
final class CalendarClock implements StoryClock {

    private static final Locale LOCALE = Locale.ENGLISH;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", LOCALE);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("MMMM d, yyyy", LOCALE);
    private static final DateTimeFormatter DAY_MONTH = DateTimeFormatter.ofPattern("MMMM d", LOCALE);
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", LOCALE);
    private static final DateTimeFormatter WEEKDAY = DateTimeFormatter.ofPattern("EEEE h:mm a", LOCALE);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("h:mm a", LOCALE);

    @Override
    public LocalDate first(SummaryType type, LocalDate date) {
        return switch (type) {
            case WEEK -> date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            case MONTH -> date.withDayOfMonth(1);
            case YEAR -> date.withDayOfYear(1);
            default -> date;
        };
    }

    @Override
    public LocalDate next(SummaryType type, LocalDate first) {
        return switch (type) {
            case WEEK -> first.plusWeeks(1);
            case MONTH -> first.plusMonths(1);
            case YEAR -> first.plusYears(1);
            default -> first.plusDays(1);
        };
    }

    @Override
    public String period(SummaryType type, LocalDate first, LocalDate last) {
        return switch (type) {
            case WEEK -> dates(first, last);
            case MONTH -> MONTH.format(first);
            case YEAR -> String.valueOf(first.getYear());
            default -> DAY.format(first);
        };
    }

    @Override
    public String dates(LocalDate first, LocalDate last) {
        return (first.getYear() == last.getYear() ? DAY_MONTH.format(first) : DATE.format(first)) + " to " + DATE.format(last);
    }

    @Override
    public String moment(ZonedDateTime at, LocalDate day) {
        return DAY.format(at) + ", " + TIME.format(at);
    }

    @Override
    public String brief(ZonedDateTime at, LocalDate day) {
        return WEEKDAY.format(at);
    }

    @Override
    public String briefSpan(ZonedDateTime from, LocalDate fromDay, ZonedDateTime to, LocalDate toDay) {
        return WEEKDAY.format(from) + " to " + (from.toLocalDate().equals(to.toLocalDate()) ? TIME.format(to) : WEEKDAY.format(to));
    }

    @Override
    public String span(ZonedDateTime from, LocalDate fromDay, ZonedDateTime to, LocalDate toDay) {
        String start = moment(from, fromDay) + " to ";
        return from.toLocalDate().equals(to.toLocalDate()) ? start + TIME.format(to) : start + moment(to, toDay);
    }
}
