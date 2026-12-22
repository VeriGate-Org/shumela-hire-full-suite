import { useAuth } from '@/contexts/AuthContext';
import { isViewOnlyRole } from '@/config/permissions';

/** Whether the signed-in person may look but not change anything. Use it to hide write controls. */
export function useViewOnly(): boolean {
  const { user } = useAuth();
  return isViewOnlyRole(user?.role);
}
