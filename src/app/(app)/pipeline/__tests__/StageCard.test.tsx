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
 * Whether a candidate is already shortlisted used to be visible only mid-hover, same as the
 * control that sets it — so there was no way to tell, at a glance, which cards already carried
 * that decision. quickActionActive fixes that the same way `selected` already keeps the checkbox
 * visible.
 */
describe('StageCard quick action visibility', () => {
  it('is hidden pre-hover when the candidate is not yet shortlisted', () => {
    render(<StageCard {...baseProps} quickAction={<span>Shortlist</span>} quickActionActive={false} />);

    const wrapper = screen.getByText('Shortlist').parentElement;
    expect(wrapper?.className).toContain('opacity-0');
  });

  it('stays fully visible once the candidate is already shortlisted', () => {
    render(<StageCard {...baseProps} quickAction={<span>Shortlist</span>} quickActionActive />);

    const wrapper = screen.getByText('Shortlist').parentElement;
    expect(wrapper?.className).toContain('opacity-100');
    expect(wrapper?.className).not.toContain('opacity-0');
  });
});
