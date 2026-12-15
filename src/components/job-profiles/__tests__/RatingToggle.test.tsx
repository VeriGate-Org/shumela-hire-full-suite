import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import RatingToggle from '../RatingToggle';

describe('RatingToggle', () => {
  it('renders both labels and marks the current value pressed', () => {
    render(
      <RatingToggle value="ESSENTIAL" options={['ESSENTIAL', 'DESIRABLE']} labels={['Essential', 'Desirable']} onChange={() => {}} />
    );
    expect(screen.getByRole('button', { name: 'Essential' })).toHaveAttribute('aria-pressed', 'true');
    expect(screen.getByRole('button', { name: 'Desirable' })).toHaveAttribute('aria-pressed', 'false');
  });

  it('calls onChange with the clicked option', async () => {
    const user = userEvent.setup();
    const onChange = jest.fn();
    render(
      <RatingToggle value="ESSENTIAL" options={['ESSENTIAL', 'IMPORTANT']} labels={['Essential', 'Important']} onChange={onChange} />
    );
    await user.click(screen.getByRole('button', { name: 'Important' }));
    expect(onChange).toHaveBeenCalledWith('IMPORTANT');
  });
});
