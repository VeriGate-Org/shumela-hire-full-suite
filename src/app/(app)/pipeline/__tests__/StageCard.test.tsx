import React from 'react';
import { render, screen } from '@testing-library/react';
import StageCard from '../StageCard';
import type { StageState } from '../stageSignal';

const STATE: StageState = { tone: 'neutral', line: null, headline: null, detail: null, action: 'none' };

const baseProps = {
  name: 'Thandi Nkosi',
  role: 'Investment Analyst',
  state: STATE,
  dwell: 'Today',
  selected: false,
  onOpen: () => {},
  onToggleSelect: () => {},
};

/**
 * The shortlist quick action used to be hover/focus-only, which hid whether a candidate was
 * already shortlisted exactly as much as whether they were not — there was no way to tell which
 * cards already carried that decision without hovering each one in turn. It is rendered plainly
 * now; `ShortlistButton` itself already tells the two states apart by colour (muted vs. green),
 * not by whether it is visible at all.
 */
describe('StageCard quick action', () => {
  it('renders without needing hover or focus', () => {
    render(<StageCard {...baseProps} quickAction={<span>Shortlist</span>} />);

    expect(screen.getByText('Shortlist')).toBeVisible();
  });

  it('renders nothing extra in the footer when there is no quick action for this card', () => {
    render(<StageCard {...baseProps} />);

    expect(screen.queryByText('Shortlist')).not.toBeInTheDocument();
  });
});
