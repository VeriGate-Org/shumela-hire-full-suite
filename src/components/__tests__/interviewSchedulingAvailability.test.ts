import { describeUnavailablePanelists, minScheduledAt, suggestionsFreeForEveryone } from '@/components/InterviewScheduler';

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

describe('describeUnavailablePanelists', () => {
  it('names a single unavailable panelist in the singular', () => {
    expect(describeUnavailablePanelists(['Jane Doe'])).toBe('Jane Doe is not available at this time');
  });

  it('names several unavailable panelists in the plural', () => {
    expect(describeUnavailablePanelists(['Jane Doe', 'John Smith']))
      .toBe('Jane Doe, John Smith are not available at this time');
  });
});

describe('suggestionsFreeForEveryone', () => {
  it('passes every suggestion through unfiltered for a single-panelist interview', () => {
    // A solo interview has no "other" panelists to check — checkAvailability never builds
    // otherChecks in that case, so a caller cannot accidentally pass a mismatched one.
    expect(suggestionsFreeForEveryone(['t1', 't2'], [])).toEqual(['t1', 't2']);
  });

  it('drops a suggestion any other panelist cannot make', () => {
    // t1: both other panelists free. t2: second panelist busy.
    expect(
      suggestionsFreeForEveryone(['t1', 't2'], [[true, true], [true, false]]),
    ).toEqual(['t1']);
  });

  it('returns nothing when no suggestion works for the whole panel', () => {
    expect(
      suggestionsFreeForEveryone(['t1', 't2'], [[false], [false]]),
    ).toEqual([]);
  });
});
