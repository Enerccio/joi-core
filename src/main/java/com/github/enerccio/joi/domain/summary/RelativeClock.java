package com.github.enerccio.joi.domain.summary;

import com.github.enerccio.joi.domain.collections.SummaryType;

import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

/**
 * The days of a story, counted from the date it began: "Day 12, 14:20". A week, a month and a year are blocks of 7, 30 and 360 days from the
 * first one ("Days 8 to 14"). A moment after midnight that still belongs to the day before says so, so that the times of a day read in order.
 */
public final class RelativeClock implements StoryClock {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH);

    private final LocalDate dayOne;

    /** @param dayOne the date of the first day */
    public RelativeClock(LocalDate dayOne) {
        this.dayOne = dayOne;
    }

    private static int length(SummaryType type) {
        return switch (type) {
            case WEEK -> 7;
            case MONTH -> 30;
            case YEAR -> 360;
            default -> 1;
        };
    }

    /** The number of the day, 1 for the first one. */
    public long day(LocalDate date) {
        return ChronoUnit.DAYS.between(dayOne, date) + 1;
    }

    @Override
    public LocalDate first(SummaryType type, LocalDate date) {
        return dayOne.plusDays(Math.floorDiv(ChronoUnit.DAYS.between(dayOne, date), (long) length(type)) * length(type));
    }

    @Override
    public LocalDate next(SummaryType type, LocalDate first) {
        return first.plusDays(length(type));
    }

    @Override
    public String period(SummaryType type, LocalDate first, LocalDate last) {
        return dates(first, last);
    }

    @Override
    public String dates(LocalDate first, LocalDate last) {
        return first.equals(last) ? "Day " + day(first) : "Days " + day(first) + " to " + day(last);
    }

    private static String time(ZonedDateTime at, LocalDate day) {
        return (at.toLocalDate().equals(day) ? "" : "after midnight, ") + TIME.format(at);
    }

    @Override
    public String moment(ZonedDateTime at, LocalDate day) {
        return "Day " + day(day) + ", " + time(at, day);
    }

    @Override
    public String brief(ZonedDateTime at, LocalDate day) {
        return moment(at, day);
    }

    @Override
    public String briefSpan(ZonedDateTime from, LocalDate fromDay, ZonedDateTime to, LocalDate toDay) {
        return span(from, fromDay, to, toDay);
    }

    @Override
    public String span(ZonedDateTime from, LocalDate fromDay, ZonedDateTime to, LocalDate toDay) {
        return moment(from, fromDay) + " to " + (fromDay.equals(toDay) ? time(to, toDay) : moment(to, toDay));
    }
}
