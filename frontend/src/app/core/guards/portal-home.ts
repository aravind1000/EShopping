import { UserRole } from '../models/auth.models';

export function portalHome(role: UserRole | null | undefined): string {
  switch (role) {
    case 'ADMIN': return '/admin/dashboard';
    case 'MERCHANT': return '/merchant/dashboard';
    case 'DELIVERY_AGENT': return '/delivery/dashboard';
    default: return '/';
  }
}
