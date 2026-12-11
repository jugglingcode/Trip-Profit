package com.tripprofit.export;

import com.tripprofit.model.SessionRecord;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Multi-session exports list sessions oldest first, like a log. */
final class SessionSort
{
	private SessionSort()
	{
	}

	static List<SessionRecord> oldestFirst(List<SessionRecord> records)
	{
		final List<SessionRecord> sorted = new ArrayList<>(records);
		sorted.sort(Comparator.comparingLong(SessionRecord::getStartTime));
		return sorted;
	}
}
