package com.exkor.kittyaddon.kitty;

/**
 * The SkyBlock calendar, for the seasonal coats. A SkyBlock year is 124 real hours: 12 months of 31 days, each day
 * 20 real minutes, counted from Day 1 of Year 1.
 */
public final class SkyBlockCalendar {
	private static final long EPOCH_MS = 1559829300000L;
	private static final long YEAR_MS = 124L * 60 * 60 * 1000;
	private static final long MONTH_MS = YEAR_MS / 12;
	private static final long DAY_MS = MONTH_MS / 31;

	/** Month index of Autumn and Late Winter (0 is Early Spring). */
	private static final int AUTUMN = 7;
	private static final int LATE_WINTER = 11;

	private SkyBlockCalendar() {
	}

	/** An event that comes around every SkyBlock year, on days {@code firstDay}..{@code lastDay} of a month. */
	public enum Event {
		SPOOKY_FESTIVAL(AUTUMN, 29, 31),
		SEASON_OF_JERRY(LATE_WINTER, 24, 26);

		final int month;
		final int firstDay;
		final int lastDay;

		Event(int month, int firstDay, int lastDay) {
			this.month = month;
			this.firstDay = firstDay;
			this.lastDay = lastDay;
		}

		public boolean active(long nowMs) {
			long inYear = Math.floorMod(nowMs - EPOCH_MS, YEAR_MS);
			int month = (int) (inYear / MONTH_MS);
			int day = (int) ((inYear % MONTH_MS) / DAY_MS) + 1;
			return month == this.month && day >= firstDay && day <= lastDay;
		}

		/** Real milliseconds until it next starts, or 0 while it's on. */
		public long untilMs(long nowMs) {
			if (active(nowMs)) {
				return 0;
			}
			long inYear = Math.floorMod(nowMs - EPOCH_MS, YEAR_MS);
			long start = month * MONTH_MS + (firstDay - 1) * DAY_MS;
			return Math.floorMod(start - inYear, YEAR_MS);
		}
	}

	/** The event that unlocks a seasonal coat. */
	public static Event eventFor(KittySprite.Coat coat) {
		return coat == KittySprite.Coat.FROST ? Event.SEASON_OF_JERRY : Event.SPOOKY_FESTIVAL;
	}

	/** "now!" or "2d 5h" until the coat's event. */
	public static String untilText(KittySprite.Coat coat) {
		long ms = eventFor(coat).untilMs(System.currentTimeMillis());
		if (ms == 0) {
			return "now!";
		}
		long hours = ms / 3_600_000;
		long minutes = ms / 60_000 % 60;
		return hours >= 24 ? hours / 24 + "d " + hours % 24 + "h" : hours > 0 ? hours + "h " + minutes + "m" : minutes + "m";
	}
}
