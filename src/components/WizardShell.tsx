'use client';

import React, { useEffect, useCallback, useRef } from 'react';
import { CheckIcon, ArrowLeftIcon, ArrowRightIcon } from '@heroicons/react/24/outline';

export interface WizardStep {
  id: string;
  label: string;
  description?: string;
  skippable?: boolean;
}

const MAX_WIDTH_CLASSES = {
  sm: 'max-w-sm',
  md: 'max-w-md',
  lg: 'max-w-lg',
  xl: 'max-w-xl',
  '2xl': 'max-w-2xl',
  '3xl': 'max-w-3xl',
  '4xl': 'max-w-4xl',
} as const;

interface WizardShellProps {
  steps: WizardStep[];
  currentStep: number;
  onNext: () => void;
  onBack: () => void;
  onSkip?: () => void;
  canProceed: boolean;
  title: string;
  subtitle?: string;
  children: React.ReactNode;
  footer?: React.ReactNode;
  variant?: 'page' | 'modal';
  maxWidth?: keyof typeof MAX_WIDTH_CLASSES;
  onClose?: () => void;
  /** Shows a Cancel button in the default footer, on every step. A custom `footer` draws its own. */
  onCancel?: () => void;
  statusIndicator?: React.ReactNode;
}

export default function WizardShell({
  steps,
  currentStep,
  onNext,
  onBack,
  onSkip,
  canProceed,
  title,
  subtitle,
  children,
  footer,
  variant = 'page',
  maxWidth = '2xl',
  onClose,
  onCancel,
  statusIndicator,
}: WizardShellProps) {
  const isFirst = currentStep === 0;
  const isLast = currentStep === steps.length - 1;
  const currentStepConfig = steps[currentStep];
  const panelRef = useRef<HTMLDivElement>(null);
  const previousFocusRef = useRef<HTMLElement | null>(null);

  const handleKeyDown = useCallback(
    (e: KeyboardEvent) => {
      if (e.key === 'Escape' && variant === 'modal' && onClose) {
        onClose();
      }
    },
    [variant, onClose],
  );

  useEffect(() => {
    document.addEventListener('keydown', handleKeyDown);
    return () => document.removeEventListener('keydown', handleKeyDown);
  }, [handleKeyDown]);

  // Body scroll lock for modal
  useEffect(() => {
    if (variant !== 'modal') return;
    const prev = document.body.style.overflow;
    document.body.style.overflow = 'hidden';
    return () => {
      document.body.style.overflow = prev;
    };
  }, [variant]);

  // Focus management for modal
  useEffect(() => {
    if (variant !== 'modal') return;
    previousFocusRef.current = document.activeElement as HTMLElement;
    const timer = setTimeout(() => panelRef.current?.focus(), 100);
    return () => {
      clearTimeout(timer);
      previousFocusRef.current?.focus();
    };
  }, [variant]);

  // Focus trap for modal
  useEffect(() => {
    if (variant !== 'modal') return;
    const panel = panelRef.current;
    if (!panel) return;

    const handleTab = (e: KeyboardEvent) => {
      if (e.key !== 'Tab') return;
      const focusable = panel.querySelectorAll<HTMLElement>(
        'button, [href], input, select, textarea, [tabindex]:not([tabindex="-1"])'
      );
      if (focusable.length === 0) return;
      const first = focusable[0];
      const last = focusable[focusable.length - 1];
      if (e.shiftKey && document.activeElement === first) {
        e.preventDefault();
        last.focus();
      } else if (!e.shiftKey && document.activeElement === last) {
        e.preventDefault();
        first.focus();
      }
    };
    document.addEventListener('keydown', handleTab);
    return () => document.removeEventListener('keydown', handleTab);
  }, [variant]);

  const stepIndicator = (
    <div className="flex items-center px-6 py-4 bg-muted dark:bg-gray-800/50 border-b border-gray-200 dark:border-gray-700 overflow-x-auto">
      {steps.map((step, index) => {
        const isCompleted = index < currentStep;
        const isCurrent = index === currentStep;
        return (
          <React.Fragment key={step.id}>
            <div className="flex items-center gap-2.5 shrink-0">
              <div
                className={`w-8 h-8 rounded-full flex items-center justify-center text-xs font-bold transition-all ${
                  isCompleted
                    ? 'bg-emerald-500 text-white'
                    : isCurrent
                      ? 'bg-cta text-cta-foreground shadow-[0_0_0_4px_rgba(241,197,75,0.2)]'
                      : 'border-2 border-gray-300 dark:border-gray-600 text-muted-foreground'
                }`}
              >
                {isCompleted ? (
                  <CheckIcon className="w-4 h-4" />
                ) : (
                  index + 1
                )}
              </div>
              <div className="min-w-0">
                <div
                  className={`text-xs font-semibold whitespace-nowrap ${
                    isCompleted
                      ? 'text-emerald-600 dark:text-emerald-400'
                      : isCurrent
                        ? 'text-gray-900'
                        : 'text-muted-foreground'
                  }`}
                >
                  {step.label}
                </div>
                {step.description && (
                  <div className="text-[10px] text-muted-foreground whitespace-nowrap">
                    {step.description}
                  </div>
                )}
              </div>
            </div>
            {index < steps.length - 1 && (
              <div
                className={`flex-1 h-0.5 mx-3 min-w-[16px] rounded-full ${
                  index < currentStep
                    ? 'bg-emerald-500'
                    : 'bg-gray-200 dark:bg-gray-700'
                }`}
              />
            )}
          </React.Fragment>
        );
      })}
    </div>
  );

  const defaultFooter = (
    <div className="flex items-center justify-between px-6 py-4 border-t border-gray-200 dark:border-gray-700">
      <div>
        {!isFirst && (
          <button
            onClick={onBack}
            className="inline-flex items-center gap-1.5 px-4 py-2 text-sm font-medium text-gray-600 border border-gray-200 dark:border-gray-700 rounded-full hover:bg-gray-50 dark:hover:bg-gray-800 transition-colors"
          >
            <ArrowLeftIcon className="w-3.5 h-3.5" />
            Back
          </button>
        )}
      </div>
      <div className="flex items-center gap-2">
        {onCancel && (
          <button
            type="button"
            onClick={onCancel}
            className="px-4 py-2 text-sm text-muted-foreground hover:text-gray-600 dark:hover:text-gray-300 transition-colors"
          >
            Cancel
          </button>
        )}
        {currentStepConfig?.skippable && onSkip && (
          <button
            onClick={onSkip}
            className="px-4 py-2 text-sm text-muted-foreground hover:text-gray-600 dark:hover:text-gray-300 transition-colors"
          >
            Skip
          </button>
        )}
        {!isLast && (
          <button
            onClick={onNext}
            disabled={!canProceed}
            className="inline-flex items-center gap-1.5 px-5 py-2 text-sm font-semibold bg-cta text-cta-foreground rounded-full hover:bg-cta/90 transition-colors disabled:opacity-40 disabled:cursor-not-allowed"
          >
            Next
            <ArrowRightIcon className="w-3.5 h-3.5" />
          </button>
        )}
      </div>
    </div>
  );

  const isModal = variant === 'modal';

  const shell = (
    // No overflow-hidden. It was clipping every absolutely-positioned menu opened inside a step
    // — the interviewer picker on the attendees step has its own max-h-60 scroller, but only the
    // sliver of it that fell inside the card was drawn, so it looked like a one-row list that had
    // lost its scrollbar. The corners are rounded by the children that touch them.
    <div className={`bg-white dark:bg-charcoal border border-gray-200 dark:border-gray-700 ${
      isModal ? 'rounded-card shadow-xl' : 'rounded-[2px] shadow-sm'
    }`}>
      {/* Header */}
      <div className="flex items-center justify-between px-6 py-4 border-b border-gray-200 dark:border-gray-700">
        <div>
          <h2 className="text-base font-bold tracking-[-0.02em] text-gray-900">
            {title}
          </h2>
          {subtitle && (
            <p className="text-xs text-gray-500 mt-0.5">{subtitle}</p>
          )}
        </div>
        <div className="flex items-center gap-3">
          {statusIndicator && (
            <span className="italic text-[10px] text-muted-foreground">
              {statusIndicator}
            </span>
          )}
          <span className="text-xs text-muted-foreground">
            Step {currentStep + 1} of {steps.length}
          </span>
          {isModal && onClose && (
            <button
              onClick={onClose}
              className="text-muted-foreground hover:text-gray-600 dark:hover:text-gray-300 transition-colors text-lg leading-none"
            >
              &times;
            </button>
          )}
        </div>
      </div>

      {/* Step indicator */}
      {stepIndicator}

      {/* Content */}
      <div className="p-6">{children}</div>

      {/* Footer */}
      {footer || defaultFooter}
    </div>
  );

  if (isModal) {
    return (
      <div className="fixed inset-0 z-50 flex items-center justify-center p-4">
        {/* Backdrop */}
        <div
          className="fixed inset-0 bg-black/50 animate-fade-in"
          onClick={onClose}
          aria-hidden="true"
        />

        {/* Dialog panel */}
        <div
          ref={panelRef}
          role="dialog"
          aria-modal="true"
          aria-label={title}
          tabIndex={-1}
          className={`relative w-full ${MAX_WIDTH_CLASSES[maxWidth]} max-h-[90vh] overflow-y-auto animate-scale-in outline-none`}
        >
          {shell}
        </div>
      </div>
    );
  }

  return shell;
}
