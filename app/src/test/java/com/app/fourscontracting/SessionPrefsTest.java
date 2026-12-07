package com.app.fourscontracting;


import com.app.fourscontracting.model.session.SessionPrefs;
import org.junit.Test;
import java.util.Calendar;
import static org.junit.Assert.*;

public class SessionPrefsTest {

    @Test
    public void testIsSameCalendarDay_sameDay() {
        Calendar cal1 = Calendar.getInstance();
        cal1.set(2026, Calendar.AUGUST, 20, 9, 0, 0);

        Calendar cal2 = Calendar.getInstance();
        cal2.set(2026, Calendar.AUGUST, 20, 16, 30, 0);

        assertTrue(SessionPrefs.isSameCalendarDay(cal1.getTimeInMillis(), cal2.getTimeInMillis()));
    }

    @Test
    public void testIsSameCalendarDay_differentDays() {
        Calendar calYesterday = Calendar.getInstance();
        calYesterday.set(2026, Calendar.AUGUST, 19, 16, 0, 0);

        Calendar calToday = Calendar.getInstance();
        calToday.set(2026, Calendar.AUGUST, 20, 9, 0, 0);

        assertFalse(SessionPrefs.isSameCalendarDay(calYesterday.getTimeInMillis(), calToday.getTimeInMillis()));
    }

    @Test
    public void testIsSameCalendarDay_invalidTimes() {
        assertFalse(SessionPrefs.isSameCalendarDay(0, System.currentTimeMillis()));
        assertFalse(SessionPrefs.isSameCalendarDay(-1, System.currentTimeMillis()));
        assertFalse(SessionPrefs.isSameDubaiCalendarDay(0, System.currentTimeMillis()));
        assertFalse(SessionPrefs.isSameDubaiCalendarDay(-1, System.currentTimeMillis()));
    }

    @Test
    public void testIsSameDubaiCalendarDay_midnightBoundaryInDubai() {
        java.util.TimeZone dubaiTz = java.util.TimeZone.getTimeZone("Asia/Dubai");
        Calendar beforeMidnight = Calendar.getInstance(dubaiTz);
        beforeMidnight.set(2026, Calendar.DECEMBER, 6, 23, 59, 0);

        Calendar afterMidnight = Calendar.getInstance(dubaiTz);
        afterMidnight.set(2026, Calendar.DECEMBER, 7, 0, 1, 0);

        Calendar laterSameDubaiDay = Calendar.getInstance(dubaiTz);
        laterSameDubaiDay.set(2026, Calendar.DECEMBER, 7, 22, 15, 0);

        assertFalse("23:59 and 00:01 Dubai must be different Dubai days",
                SessionPrefs.isSameDubaiCalendarDay(beforeMidnight.getTimeInMillis(), afterMidnight.getTimeInMillis()));
        assertTrue("00:01 and 22:15 Dubai must be the same Dubai day",
                SessionPrefs.isSameDubaiCalendarDay(afterMidnight.getTimeInMillis(), laterSameDubaiDay.getTimeInMillis()));
    }
}
