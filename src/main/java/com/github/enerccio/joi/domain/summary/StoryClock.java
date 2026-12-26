package com.github.enerccio.joi.domain.summary;

import com.github.enerccio.joi.domain.collections.SummaryType;

import java.time.LocalDate;
import java.time.ZonedDateTime;

/**
 * How the time of a conversation is counted and said: on the calendar ({@link #CALENDAR}) or in days of a story ({@link RelativeClock}). It
 * says where a week, a month and a year begin, and the words for a time in what the model reads. The dates are those of her days
 * ({@link SummaryDays#dateOf}). Pure, and never dependent on the time now, so that the same time always reads the same.
 */
public interface StoryClock {

    StoryClock CALENDAR = new CalendarClock();

    /** The first date of the day, week, month or year the date is in. */
    LocalDate first(SummaryType type, LocalDate date);

    /** The first date of the one after it. */
    LocalDate next(SummaryType type, LocalDate first);

    /** A whole day, week, month or year, in words. */
    String period(SummaryType type, LocalDate first, LocalDate last);

    /** From one date to another, in words. */
    String dates(LocalDate first, LocalDate last);

    /** One moment, as a day and a time. {@code day} is the date of her day it belongs to, the day before after midnight. */
    String moment(ZonedDateTime at, LocalDate day);

    /** One moment of the last days, shorter where the day is known without its date. */
    String brief(ZonedDateTime at, LocalDate day);

    /** From one such moment to another. */
    String briefSpan(ZonedDateTime from, LocalDate fromDay, ZonedDateTime to, LocalDate toDay);

    /** From one moment to another, with the times; the day once when it is the same one. */
    String span(ZonedDateTime from, LocalDate fromDay, ZonedDateTime to, LocalDate toDay);
}
