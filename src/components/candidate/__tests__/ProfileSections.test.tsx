/**
 * The candidate profile's edit controls: every one of these was markup with no handler.
 */
import React from 'react';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import {
  DocumentsSection,
  EducationSection,
  ExperienceSection,
  SkillsSection,
  toEducation,
  toExperience,
} from '@/components/candidate/ProfileSections';

beforeEach(() => {
  window.confirm = jest.fn(() => true);
});

describe('ExperienceSection', () => {
  it('adds a role and saves it in the staff form\'s shape', async () => {
    const user = userEvent.setup({ delay: null });
    const onSave = jest.fn().mockResolvedValue(undefined);
    render(<ExperienceSection items={[]} editing onSave={onSave} />);

    await user.click(screen.getByRole('button', { name: /add experience/i }));
    const save = screen.getByRole('button', { name: 'Save' });
    expect(save).toBeDisabled();

    await user.type(screen.getByLabelText('Job title'), 'Analyst');
    await user.type(screen.getByLabelText('Company'), 'IDC');
    await user.type(screen.getByLabelText('Start date'), '2022-03');
    await user.click(screen.getByLabelText('I currently work here'));
    await user.click(save);

    await waitFor(() => expect(onSave).toHaveBeenCalledTimes(1));
    expect(onSave.mock.calls[0][0]).toEqual([
      { company: 'IDC', position: 'Analyst', startDate: '2022-03', endDate: '', description: '' },
    ]);
    expect(await screen.findByRole('status')).toHaveTextContent('Saved.');
  });

  it('edits and removes an existing role', async () => {
    const user = userEvent.setup({ delay: null });
    const onSave = jest.fn().mockResolvedValue(undefined);
    const items = [{ company: 'IDC', position: 'Analyst', startDate: '2022-03', endDate: '2024-01', description: '' }];
    const { rerender } = render(<ExperienceSection items={items} editing onSave={onSave} />);

    await user.click(screen.getByRole('button', { name: 'Edit Analyst' }));
    const title = screen.getByLabelText('Job title');
    await user.clear(title);
    await user.type(title, 'Senior Analyst');
    await user.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(onSave).toHaveBeenCalledTimes(1));
    expect(onSave.mock.calls[0][0][0]).toMatchObject({ position: 'Senior Analyst', endDate: '2024-01' });

    rerender(<ExperienceSection items={onSave.mock.calls[0][0]} editing onSave={onSave} />);
    await user.click(screen.getByRole('button', { name: 'Remove Senior Analyst' }));
    await waitFor(() => expect(onSave).toHaveBeenCalledTimes(2));
    expect(onSave.mock.calls[1][0]).toEqual([]);
  });

  it('says so when the save is refused, and keeps the form open', async () => {
    const user = userEvent.setup({ delay: null });
    const onSave = jest.fn().mockRejectedValue(new Error('You do not have permission.'));
    render(<ExperienceSection items={[]} editing onSave={onSave} />);

    await user.click(screen.getByRole('button', { name: /add experience/i }));
    await user.type(screen.getByLabelText('Job title'), 'Analyst');
    await user.type(screen.getByLabelText('Company'), 'IDC');
    await user.type(screen.getByLabelText('Start date'), '2022-03');
    await user.click(screen.getByRole('button', { name: 'Save' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('You do not have permission.');
    expect(screen.getByLabelText('Job title')).toHaveValue('Analyst');
  });

  it('shows no edit controls outside edit mode', () => {
    render(<ExperienceSection items={[]} editing={false} onSave={jest.fn()} />);
    expect(screen.queryByRole('button', { name: /add experience/i })).not.toBeInTheDocument();
  });
});

describe('EducationSection', () => {
  it('adds a qualification with its year as a number', async () => {
    const user = userEvent.setup({ delay: null });
    const onSave = jest.fn().mockResolvedValue(undefined);
    render(<EducationSection items={[]} editing onSave={onSave} />);

    await user.click(screen.getByRole('button', { name: /add education/i }));
    await user.type(screen.getByLabelText('Qualification'), 'BCom');
    await user.type(screen.getByLabelText('Field of study'), 'Accounting');
    await user.type(screen.getByLabelText('Institution'), 'Wits');
    await user.type(screen.getByLabelText('Year completed'), '2019');
    await user.click(screen.getByRole('button', { name: 'Save' }));

    await waitFor(() => expect(onSave).toHaveBeenCalled());
    expect(onSave.mock.calls[0][0]).toEqual([
      { institution: 'Wits', degree: 'BCom', fieldOfStudy: 'Accounting', graduationYear: 2019 },
    ]);
  });
});

describe('SkillsSection', () => {
  it('adds a skill, refuses a duplicate, and removes one', async () => {
    const user = userEvent.setup({ delay: null });
    const onSave = jest.fn().mockResolvedValue(undefined);
    render(<SkillsSection items={['Excel']} editing onSave={onSave} />);

    await user.click(screen.getByRole('button', { name: /add skill/i }));
    await user.type(screen.getByLabelText('Skill'), 'excel');
    expect(screen.getByRole('button', { name: 'Add' })).toBeDisabled();
    expect(screen.getByText(/already on your profile/)).toBeInTheDocument();

    await user.clear(screen.getByLabelText('Skill'));
    await user.type(screen.getByLabelText('Skill'), 'Power BI');
    await user.click(screen.getByRole('button', { name: 'Add' }));
    await waitFor(() => expect(onSave).toHaveBeenCalledWith(['Excel', 'Power BI']));

    await user.click(screen.getByRole('button', { name: 'Remove Excel' }));
    await waitFor(() => expect(onSave).toHaveBeenLastCalledWith([]));
  });
});

describe('DocumentsSection', () => {
  const doc = { id: 'd1', name: 'cv.pdf', type: 'CV', uploadedAt: '2026-12-19T10:00:00', size: 2048 };

  it('uploads a chosen file with its type', async () => {
    const user = userEvent.setup({ delay: null });
    const onUpload = jest.fn().mockResolvedValue(undefined);
    render(<DocumentsSection items={[]} editing onUpload={onUpload} onDelete={jest.fn()} onOpen={jest.fn()} />);

    await user.click(screen.getByRole('button', { name: /upload document/i }));
    await user.selectOptions(screen.getByLabelText('Document type'), 'QUALIFICATION');
    const file = new File(['%PDF'], 'bcom.pdf', { type: 'application/pdf' });
    await user.upload(screen.getByLabelText('File'), file);
    await user.click(screen.getByRole('button', { name: 'Upload' }));

    await waitFor(() => expect(onUpload).toHaveBeenCalledWith('QUALIFICATION', file));
    expect(await screen.findByRole('status')).toHaveTextContent('Uploaded.');
  });

  it('refuses a file the server would refuse, before sending it', async () => {
    const user = userEvent.setup({ delay: null, applyAccept: false });
    const onUpload = jest.fn();
    render(<DocumentsSection items={[]} editing onUpload={onUpload} onDelete={jest.fn()} onOpen={jest.fn()} />);

    await user.click(screen.getByRole('button', { name: /upload document/i }));
    await user.upload(screen.getByLabelText('File'), new File(['img'], 'photo.png', { type: 'image/png' }));

    expect(screen.getByRole('alert')).toHaveTextContent('Only PDF and Word documents');
    expect(screen.getByRole('button', { name: 'Upload' })).toBeDisabled();
  });

  it('opens a document, and deletes it only in edit mode', async () => {
    const user = userEvent.setup({ delay: null });
    const onOpen = jest.fn().mockResolvedValue(undefined);
    const onDelete = jest.fn().mockResolvedValue(undefined);
    const { rerender } = render(
      <DocumentsSection items={[doc]} editing={false} onUpload={jest.fn()} onDelete={onDelete} onOpen={onOpen} />,
    );
    expect(screen.getByText('CV')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Delete cv.pdf' })).not.toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Open cv.pdf' }));
    expect(onOpen).toHaveBeenCalledWith(doc);

    rerender(<DocumentsSection items={[doc]} editing onUpload={jest.fn()} onDelete={onDelete} onOpen={onOpen} />);
    await user.click(screen.getByRole('button', { name: 'Delete cv.pdf' }));
    await waitFor(() => expect(onDelete).toHaveBeenCalledWith(doc));
  });
});

describe('reading stored entries', () => {
  it('reads what the staff profile form writes', () => {
    expect(toExperience({ company: 'IDC', position: 'Analyst', startDate: '2022-03-01', endDate: null }))
      .toEqual({ company: 'IDC', position: 'Analyst', startDate: '2022-03-01', endDate: '', description: '' });
    expect(toEducation({ institution: 'Wits', degree: 'BCom', fieldOfStudy: 'Accounting', graduationYear: '2019' }))
      .toEqual({ institution: 'Wits', degree: 'BCom', fieldOfStudy: 'Accounting', graduationYear: 2019 });
  });
});
