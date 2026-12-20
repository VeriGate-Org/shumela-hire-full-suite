import { AvailableBoard } from '@/types/jobBoard';

/** This product's own two surfaces; every other board is an external job board. */
export const OWN_CHANNELS = ['INTERNAL_PORTAL', 'PUBLIC_WEBSITE'];

/**
 * The channels pre-ticked when publishing: the tenant's default-approved set from Settings
 * (register #42). A tenant that has never configured one gets our own two surfaces, the internal
 * job board and the careers site, rather than every board at once.
 */
export function initialChannelSelection(boards: AvailableBoard[]): Set<string> {
  const approved = boards.filter((b) => b.isDefaultApproved).map((b) => b.type);
  if (approved.length > 0) return new Set(approved);
  return new Set(boards.filter((b) => OWN_CHANNELS.includes(b.type)).map((b) => b.type));
}

/** Our own surfaces first, then external boards, each in the order the server listed them. */
export function orderChannels(boards: AvailableBoard[]): AvailableBoard[] {
  const own = OWN_CHANNELS
    .map((type) => boards.find((b) => b.type === type))
    .filter((b): b is AvailableBoard => Boolean(b));
  return [...own, ...boards.filter((b) => !OWN_CHANNELS.includes(b.type))];
}

/** Plain-language note under a channel. */
export function channelNote(board: AvailableBoard & { status?: string }): string {
  if (board.type === 'INTERNAL_PORTAL') return 'Visible to employees on the internal job board';
  if (board.type === 'PUBLIC_WEBSITE') return 'Listed on the public careers site';
  if (board.status === 'connected') return 'Posted automatically';
  return 'Recorded as a manual posting: someone places the advert on this board';
}
