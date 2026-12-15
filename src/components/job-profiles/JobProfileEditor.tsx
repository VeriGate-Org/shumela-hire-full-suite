'use client';

import React, { useState, useEffect } from 'react';
import { JobProfile, JobProfileContent } from '@/types/jobProfile';
import { jobProfileService } from '@/services/jobProfileService';
import JobProfileVersionHistory from './JobProfileVersionHistory';
import RichTextEditor from '@/components/richtext/RichTextEditor';
import { stripHtmlToPlainText } from '@/lib/richText';
import { ClockIcon, DocumentCheckIcon } from '@heroicons/react/24/outline';

interface JobProfileEditorProps {
  jobProfile?: JobProfile;
  onSave: () => void;
  onCancel: () => void;
  className?: string;
}

const EMPTY_CONTENT: JobProfileContent = {
  title: '',
  department: '',
  description: '',
  requirements: '',
  responsibilities: '',
  qualifications: '',
  reportingTo: '',
  division: '',
  managesOthers: false,
  occupationalLevel: '',
  jobFamily: '',
  jobGrade: '',
  levelOfWork: '',
  criticalCoreScarceRole: '',
  jobAnalyst: '',
  subjectMatterExperts: '',
  assessmentBatteryAndNorm: '',
};

const inputClasses =
  'w-full border border-border rounded-control px-3 py-2 bg-background text-foreground text-sm focus:ring-2 focus:ring-cta/40 focus:border-primary';
const labelClasses = 'block text-xs font-medium text-muted-foreground uppercase tracking-[0.05em] mb-1.5';

function ManagesOthersToggle({ checked, onChange }: { checked: boolean; onChange: (v: boolean) => void }) {
  return (
    <button
      type="button"
      role="switch"
      aria-checked={checked}
      aria-label="Manages others"
      onClick={() => onChange(!checked)}
      className={`relative inline-flex h-6 w-11 shrink-0 items-center rounded-full transition-colors cursor-pointer ${
        checked ? 'bg-accent-teal' : 'bg-border'
      }`}
    >
      <span
        className={`inline-block h-[18px] w-[18px] rounded-full bg-white shadow-sm transition-transform ${
          checked ? 'translate-x-[22px]' : 'translate-x-[3px]'
        }`}
      />
    </button>
  );
}

const JobProfileEditor: React.FC<JobProfileEditorProps> = ({
  jobProfile,
  onSave,
  onCancel,
  className = '',
}) => {
  const [content, setContent] = useState<JobProfileContent>(EMPTY_CONTENT);
  const [changeReason, setChangeReason] = useState('');
  const [loading, setLoading] = useState(false);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [showVersionHistory, setShowVersionHistory] = useState(false);

  useEffect(() => {
    if (!jobProfile) {
      setContent(EMPTY_CONTENT);
      setChangeReason('');
      setShowVersionHistory(false);
      return;
    }
    const load = async () => {
      setLoading(true);
      setError(null);
      const detail = await jobProfileService.getProfile(jobProfile.id);
      if (detail) {
        const { currentVersion: v } = detail;
        setContent({
          title: v.title,
          department: v.department,
          description: v.description,
          requirements: v.requirements,
          responsibilities: v.responsibilities,
          qualifications: v.qualifications,
          reportingTo: v.reportingTo || '',
          division: v.division || '',
          managesOthers: v.managesOthers || false,
          occupationalLevel: v.occupationalLevel || '',
          jobFamily: v.jobFamily || '',
          jobGrade: v.jobGrade || '',
          levelOfWork: v.levelOfWork || '',
          criticalCoreScarceRole: v.criticalCoreScarceRole || '',
          jobAnalyst: v.jobAnalyst || '',
          subjectMatterExperts: v.subjectMatterExperts || '',
          assessmentBatteryAndNorm: v.assessmentBatteryAndNorm || '',
        });
      } else {
        setError('Failed to load this job profile');
      }
      setLoading(false);
    };
    load();
  }, [jobProfile]);

  const handleChange = (field: keyof JobProfileContent, value: string) => {
    setContent((prev) => ({ ...prev, [field]: value }));
  };

  const canSave = content.title.trim() && content.department.trim() && stripHtmlToPlainText(content.description).trim();

  const handleSave = async () => {
    if (!canSave) {
      setError('Title, department and description are required');
      return;
    }
    try {
      setSaving(true);
      setError(null);
      if (jobProfile) {
        const updated = await jobProfileService.updateProfile(jobProfile.id, content, changeReason || undefined);
        if (!updated) throw new Error('Failed to update job profile');
      } else {
        await jobProfileService.createProfile(content);
      }
      onSave();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to save job profile');
    } finally {
      setSaving(false);
    }
  };

  const contentFields: Array<{ key: 'description' | 'requirements' | 'responsibilities' | 'qualifications'; label: string }> = [
    { key: 'description', label: 'Job Purpose' },
    { key: 'requirements', label: 'Requirements' },
    { key: 'responsibilities', label: 'Responsibilities' },
    { key: 'qualifications', label: 'Qualifications' },
  ];

  return (
    <div className={`bg-card rounded-card ${className}`}>
      <div className="px-4 md:px-5 py-4 border-b border-border">
        <div className="flex items-center justify-between">
          <div>
            <h2 className="text-lg font-semibold text-foreground">
              {jobProfile ? 'Edit Job Profile' : 'Create New Job Profile'}
            </h2>
            <p className="text-xs text-muted-foreground mt-0.5">
              {jobProfile ? `Editing: ${jobProfile.title}` : 'Create a reusable role template for new requisitions'}
            </p>
          </div>
          {jobProfile && (
            <button
              onClick={() => setShowVersionHistory((v) => !v)}
              aria-label={showVersionHistory ? 'Hide version history' : 'Show version history'}
              className={`inline-flex items-center px-3 py-1.5 text-xs rounded-full transition-colors ${
                showVersionHistory
                  ? 'border-2 border-cta text-cta'
                  : 'border border-border text-muted-foreground hover:bg-accent'
              }`}
            >
              <ClockIcon className="w-3.5 h-3.5 mr-1" />
              Version history
            </button>
          )}
        </div>
      </div>

      <div className="p-4 md:p-5">
        {error && (
          <div className="mb-5 p-4 bg-destructive/10 border border-destructive/30 rounded-card">
            <div className="text-destructive text-sm">{error}</div>
          </div>
        )}

        {showVersionHistory && jobProfile ? (
          <JobProfileVersionHistory jobProfileId={jobProfile.id} />
        ) : loading ? (
          <div className="text-sm text-muted-foreground">Loading…</div>
        ) : (
          <>
            <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
              <div>
                <label className={labelClasses}>
                  Title<span className="text-error font-bold" aria-hidden="true"> *</span>
                  <span className="sr-only">(required)</span>
                </label>
                <input
                  type="text"
                  value={content.title}
                  onChange={(e) => handleChange('title', e.target.value)}
                  className={inputClasses}
                  placeholder="e.g., Investment Analyst"
                />
              </div>
              <div>
                <label className={labelClasses}>
                  Department<span className="text-error font-bold" aria-hidden="true"> *</span>
                  <span className="sr-only">(required)</span>
                </label>
                <input
                  type="text"
                  value={content.department}
                  onChange={(e) => handleChange('department', e.target.value)}
                  className={inputClasses}
                  placeholder="e.g., Corporate Finance"
                />
              </div>
              <div>
                <label className={labelClasses}>Reporting Into</label>
                <input
                  type="text"
                  value={content.reportingTo || ''}
                  onChange={(e) => handleChange('reportingTo', e.target.value)}
                  className={inputClasses}
                  placeholder="e.g., Senior Human Capital Business Partner"
                />
              </div>
              <div>
                <label className={labelClasses}>Division</label>
                <input
                  type="text"
                  value={content.division || ''}
                  onChange={(e) => handleChange('division', e.target.value)}
                  className={inputClasses}
                  placeholder="e.g., Human Capital (HC)"
                />
              </div>
              <div>
                <label className={labelClasses}>Occupational Level (EEA)</label>
                <input
                  type="text"
                  value={content.occupationalLevel || ''}
                  onChange={(e) => handleChange('occupationalLevel', e.target.value)}
                  className={inputClasses}
                  placeholder="e.g., Skilled Technical"
                />
              </div>
              <div>
                <label className={labelClasses}>Job Family</label>
                <input
                  type="text"
                  value={content.jobFamily || ''}
                  onChange={(e) => handleChange('jobFamily', e.target.value)}
                  className={inputClasses}
                  placeholder="e.g., Human Capital"
                />
              </div>
              <div>
                <label className={labelClasses}>Job Grade</label>
                <input
                  type="text"
                  value={content.jobGrade || ''}
                  onChange={(e) => handleChange('jobGrade', e.target.value)}
                  className={inputClasses}
                  placeholder="e.g., P Band"
                />
              </div>
              <div>
                <label className={labelClasses}>Level of Work</label>
                <input
                  type="text"
                  value={content.levelOfWork || ''}
                  onChange={(e) => handleChange('levelOfWork', e.target.value)}
                  className={inputClasses}
                />
              </div>
              <div>
                <label className={labelClasses}>Critical/Core/Scarce Role</label>
                <input
                  type="text"
                  value={content.criticalCoreScarceRole || ''}
                  onChange={(e) => handleChange('criticalCoreScarceRole', e.target.value)}
                  className={inputClasses}
                />
              </div>
              <div className="flex items-center justify-between">
                <label className={`${labelClasses} mb-0`}>Manages Others</label>
                <ManagesOthersToggle
                  checked={!!content.managesOthers}
                  onChange={(v) => setContent((prev) => ({ ...prev, managesOthers: v }))}
                />
              </div>
            </div>

            <div className="space-y-4 mt-4">
              {contentFields.map(({ key, label }) => (
                <div key={key}>
                  <label className={labelClasses}>
                    {label}
                    {key === 'description' && (
                      <>
                        <span className="text-error font-bold" aria-hidden="true"> *</span>
                        <span className="sr-only">(required)</span>
                      </>
                    )}
                  </label>
                  <RichTextEditor
                    value={content[key]}
                    onChange={(html) => handleChange(key, html)}
                  />
                </div>
              ))}
            </div>

            <div className="space-y-4 mt-8 pt-6 border-t border-border">
              <h3 className="text-xs font-bold text-foreground uppercase tracking-[0.08em]">Role Profile Detail</h3>
              <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
                <div>
                  <label className={labelClasses}>Job Analyst</label>
                  <input
                    type="text"
                    value={content.jobAnalyst || ''}
                    onChange={(e) => handleChange('jobAnalyst', e.target.value)}
                    className={inputClasses}
                  />
                </div>
                <div>
                  <label className={labelClasses}>Subject Matter Experts Involved</label>
                  <input
                    type="text"
                    value={content.subjectMatterExperts || ''}
                    onChange={(e) => handleChange('subjectMatterExperts', e.target.value)}
                    className={inputClasses}
                  />
                </div>
                <div className="md:col-span-2">
                  <label className={labelClasses}>Assessment Battery & Norm</label>
                  <input
                    type="text"
                    value={content.assessmentBatteryAndNorm || ''}
                    onChange={(e) => handleChange('assessmentBatteryAndNorm', e.target.value)}
                    className={inputClasses}
                  />
                </div>
              </div>
            </div>

            {jobProfile && (
              <div className="mt-4">
                <label className={labelClasses}>Reason for this change (optional)</label>
                <input
                  type="text"
                  value={changeReason}
                  onChange={(e) => setChangeReason(e.target.value)}
                  className={inputClasses}
                  placeholder="e.g., Updated requirements for new grading"
                />
              </div>
            )}
          </>
        )}
      </div>

      <div className="px-4 md:px-5 py-4 border-t border-border flex justify-end space-x-3">
        <button
          onClick={onCancel}
          className="px-4 py-2 border border-border text-muted-foreground text-sm rounded-full hover:bg-accent transition-colors"
        >
          Cancel
        </button>
        {!showVersionHistory && (
          <button
            onClick={handleSave}
            disabled={saving || !canSave}
            className="inline-flex items-center px-4 py-2 border-2 border-cta text-sm font-medium rounded-full text-cta-on-surface bg-transparent hover:bg-cta hover:text-cta-foreground disabled:opacity-50 uppercase tracking-wider transition-colors"
          >
            {saving ? (
              <>
                <div className="w-4 h-4 border-2 border-current border-t-transparent rounded-full animate-spin mr-2"></div>
                Saving...
              </>
            ) : (
              <>
                <DocumentCheckIcon className="w-4 h-4 mr-2" />
                {jobProfile ? 'Save New Version' : 'Create Profile'}
              </>
            )}
          </button>
        )}
      </div>
    </div>
  );
};

export default JobProfileEditor;
