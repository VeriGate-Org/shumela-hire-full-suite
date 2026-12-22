/**
 * Register #45 — covers the one failure mode this session has repeatedly caught elsewhere
 * (#57/#58-style: a backend check with no frontend consumer): the missing-from-profile warning
 * must actually render, not just be computed and discarded.
 */
import React from 'react';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import CompetencyEditor from '@/components/requisitions/CompetencyEditor';
import { RequisitionCompetency } from '@/types/workflow';

describe('CompetencyEditor', () => {
  it('renders the three category groups', () => {
    render(<CompetencyEditor value={[]} onChange={jest.fn()} />);

    expect(screen.getByText('Leadership')).toBeInTheDocument();
    expect(screen.getByText('Technical')).toBeInTheDocument();
    expect(screen.getByText('Behavioural')).toBeInTheDocument();
  });

  it('surfaces a behavioural competency the job profile specifies but this requisition is missing', () => {
    render(<CompetencyEditor value={[]} onChange={jest.fn()} missingFromProfile={['Resilience']} />);

    expect(screen.getByText(/Resilience/)).toBeInTheDocument();
  });

  it('renders nothing extra when there is nothing missing', () => {
    render(<CompetencyEditor value={[]} onChange={jest.fn()} missingFromProfile={[]} />);

    expect(screen.queryByText(/missing here/)).not.toBeInTheDocument();
  });

  it('marks a competency pre-filled from the job profile distinctly from a hand-typed one', () => {
    const value: RequisitionCompetency[] = [
      { category: 'BEHAVIOURAL', competencyName: 'Teamwork', required: true },
      { category: 'BEHAVIOURAL', competencyName: 'Custom one', required: true },
    ];

    render(
      <CompetencyEditor value={value} onChange={jest.fn()} fromJobProfile={new Set(['Teamwork'])} />,
    );

    const badges = screen.getAllByText('From job profile');
    expect(badges).toHaveLength(1);
  });

  it('adding a competency calls onChange with the new entry appended', async () => {
    const user = userEvent.setup();
    const onChange = jest.fn();
    render(<CompetencyEditor value={[]} onChange={onChange} />);

    await user.type(screen.getByPlaceholderText('Add a leadership competency'), 'Decisiveness');
    await user.click(screen.getAllByText('Add')[0]);

    expect(onChange).toHaveBeenCalledWith([
      { category: 'LEADERSHIP', competencyName: 'Decisiveness', required: true },
    ]);
  });

  it('removing a competency calls onChange without it', async () => {
    const user = userEvent.setup();
    const onChange = jest.fn();
    const value: RequisitionCompetency[] = [
      { category: 'TECHNICAL', competencyName: 'Risk modelling', required: true },
    ];
    render(<CompetencyEditor value={value} onChange={onChange} />);

    await user.click(screen.getByLabelText('Remove Risk modelling'));

    expect(onChange).toHaveBeenCalledWith([]);
  });
});
