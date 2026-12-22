'use client';

import React from 'react';
import { ROLE_DISPLAY_NAMES, UserRole } from '../../contexts/AuthContext';
import AdminDashboard from './role-dashboards/AdminDashboard';
import HRDashboard from './role-dashboards/HRDashboard';
import HiringManagerDashboard from './role-dashboards/HiringManagerDashboard';
import LineManagerDashboard from './role-dashboards/LineManagerDashboard';
import RecruiterDashboard from './role-dashboards/RecruiterDashboard';
import HrAdministratorDashboard from './role-dashboards/HrAdministratorDashboard';
import InterviewerDashboard from './role-dashboards/InterviewerDashboard';
import ApplicantDashboard from './role-dashboards/ApplicantDashboard';
import EmployeeDashboard from './role-dashboards/EmployeeDashboard';
import ExecutiveDashboard from './role-dashboards/ExecutiveDashboard';
import PlatformOwnerDashboard from './role-dashboards/PlatformOwnerDashboard';

interface RoleDashboardProps {
  role: UserRole;
  selectedTimeframe: string;
  onTimeframeChange: (timeframe: string) => void;
  /**
   * The page's actions, handed to whichever role dashboard renders — that component owns the band,
   * and the band owns the actions. The page was drawing a second band purely to hold them.
   */
  actions?: React.ReactNode;
}

const RoleDashboard: React.FC<RoleDashboardProps> = ({
  role,
  selectedTimeframe,
  onTimeframeChange,
  actions
}) => {
    // The band titles itself with the role being viewed, from the same source the switcher reads —
  // it said "Hiring Manager" while the switcher said "Viewing as Talent Acquisition".
  const dashboardProps = { selectedTimeframe, onTimeframeChange, actions, roleLabel: ROLE_DISPLAY_NAMES[role] };

  switch (role) {
    case 'ADMIN':
      return <AdminDashboard {...dashboardProps} />;
    case 'HR_MANAGER':
      return <HRDashboard {...dashboardProps} />;
    case 'LINE_MANAGER':
      return <LineManagerDashboard {...dashboardProps} />;
    case 'HIRING_MANAGER':
      return <HiringManagerDashboard {...dashboardProps} />;
    case 'RECRUITER':
      return <RecruiterDashboard {...dashboardProps} />;
    case 'HR_ADMINISTRATOR':
      return <HrAdministratorDashboard {...dashboardProps} />;
    case 'INTERVIEWER':
      return <InterviewerDashboard {...dashboardProps} />;
    case 'EMPLOYEE':
      return <EmployeeDashboard {...dashboardProps} />;
    case 'APPLICANT':
      return <ApplicantDashboard {...dashboardProps} />;
    case 'EXECUTIVE':
      return <ExecutiveDashboard {...dashboardProps} />;
    case 'PLATFORM_OWNER':
      return <PlatformOwnerDashboard {...dashboardProps} />;
    default:
      return null;
  }
};

export default RoleDashboard;
