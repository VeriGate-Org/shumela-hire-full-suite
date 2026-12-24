import {
  businessHourSlots,
  dayKey,
  isSlotFreeOfBusy,
  isWeekendDay,
  minScheduledAt,
  rangesOverlap,
  shiftMonth,
  toBusyRange,
  toScheduledAtValue,
} from '@/components/InterviewScheduler';

describe('minScheduledAt', () => {
  it('is exactly two hours ahead of the given instant', () => {
    const now = new Date('2027-03-15T09:00:00').getTime();
    expect(minScheduledAt(now)).toBe('2027-03-15T11:00');
  });

  it('carries across a day boundary', () => {
    const now = new Date('2027-03-15T23:00:00').getTime();
    expect(minScheduledAt(now)).toBe('2027-03-16T01:00');
  });

  it('pads single-digit month, day, hour and minute', () => {
    const now = new Date('2027-01-05T07:05:00').getTime();
    expect(minScheduledAt(now)).toBe('2027-01-05T09:05');
  });
});

describe('dayKey / toScheduledAtValue', () => {
  it('formats a date as YYYY-MM-DD with zero-padding', () => {
    expect(dayKey(new Date(2027, 0, 5))).toBe('2027-01-05');
  });

  it('formats a full scheduledAt value with zero-padded hour and minute', () => {
    expect(toScheduledAtValue(new Date(2027, 0, 5, 9, 5))).toBe('2027-01-05T09:05');
  });
});

describe('isWeekendDay', () => {
  it('treats Saturday and Sunday as weekend', () => {
    expect(isWeekendDay(new Date(2027, 0, 9))).toBe(true); // Saturday
    expect(isWeekendDay(new Date(2027, 0, 10))).toBe(true); // Sunday
  });

  it('treats weekdays as not weekend', () => {
    expect(isWeekendDay(new Date(2027, 0, 11))).toBe(false); // Monday
  });
});

describe('businessHourSlots', () => {
  it('starts at 08:00 and ends in time for the slot to still fit before 18:00', () => {
    const slots = businessHourSlots(60);
    expect(slots[0]).toBe('08:00');
    expect(slots[slots.length - 1]).toBe('17:00'); // 17:00 + 60min = 18:00, exactly fits
  });

  it('excludes a start time whose end would run past business hours', () => {
    const slots = businessHourSlots(60);
    expect(slots).not.toContain('17:30'); // 17:30 + 60min = 18:30, too late
  });

  it('fits more slots for a shorter duration', () => {
    expect(businessHourSlots(30).length).toBeGreaterThan(businessHourSlots(90).length);
  });
});

describe('rangesOverlap / isSlotFreeOfBusy', () => {
  it('detects a genuine overlap', () => {
    expect(rangesOverlap(
      new Date(2027, 0, 12, 9, 0), new Date(2027, 0, 12, 9, 30),
      new Date(2027, 0, 12, 9, 15), new Date(2027, 0, 12, 10, 0),
    )).toBe(true);
  });

  it('back-to-back slots do not overlap', () => {
    expect(rangesOverlap(
      new Date(2027, 0, 12, 9, 0), new Date(2027, 0, 12, 9, 30),
      new Date(2027, 0, 12, 9, 30), new Date(2027, 0, 12, 10, 0),
    )).toBe(false);
  });

  it('a slot is free only when it clashes with none of the busy ranges', () => {
    const busy = [{ start: new Date(2027, 0, 12, 10, 0), end: new Date(2027, 0, 12, 10, 30) }];
    expect(isSlotFreeOfBusy(new Date(2027, 0, 12, 9, 0), new Date(2027, 0, 12, 9, 30), busy)).toBe(true);
    expect(isSlotFreeOfBusy(new Date(2027, 0, 12, 10, 0), new Date(2027, 0, 12, 10, 30), busy)).toBe(false);
  });
});

describe('toBusyRange', () => {
  it('parses scheduledAt as local time and adds durationMinutes, never through toISOString', () => {
    const range = toBusyRange({ scheduledAt: '2027-01-12T09:30:00', durationMinutes: 45 });
    expect(range.start).toEqual(new Date(2027, 0, 12, 9, 30));
    expect(range.end).toEqual(new Date(2027, 0, 12, 10, 15));
  });
});

describe('shiftMonth', () => {
  it('moves forward within the same year', () => {
    expect(shiftMonth({ year: 2027, month: 3 }, 1)).toEqual({ year: 2027, month: 4 });
  });

  it('rolls over into the next year', () => {
    expect(shiftMonth({ year: 2027, month: 12 }, 1)).toEqual({ year: 2028, month: 1 });
  });

  it('rolls back into the previous year', () => {
    expect(shiftMonth({ year: 2027, month: 1 }, -1)).toEqual({ year: 2026, month: 12 });
  });
});
