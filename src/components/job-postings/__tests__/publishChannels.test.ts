import { channelNote, initialChannelSelection, orderChannels } from '../publishChannels';
import { AvailableBoard } from '@/types/jobBoard';

const board = (type: string, isDefaultApproved = false): AvailableBoard =>
  ({ type, displayName: type, requiresApiIntegration: false, isDefaultApproved });

describe('initialChannelSelection', () => {
  it('pre-ticks the default-approved channels from Settings', () => {
    const selected = initialChannelSelection([
      board('INTERNAL_PORTAL', true), board('PUBLIC_WEBSITE'), board('LINKEDIN', true), board('PNET'),
    ]);
    expect([...selected].sort()).toEqual(['INTERNAL_PORTAL', 'LINKEDIN']);
  });

  it('falls back to our own two surfaces when Settings has no defaults', () => {
    const selected = initialChannelSelection([board('LINKEDIN'), board('INTERNAL_PORTAL'), board('PUBLIC_WEBSITE')]);
    expect([...selected].sort()).toEqual(['INTERNAL_PORTAL', 'PUBLIC_WEBSITE']);
  });
});

describe('orderChannels', () => {
  it('lists our own surfaces first', () => {
    expect(orderChannels([board('LINKEDIN'), board('PUBLIC_WEBSITE'), board('INTERNAL_PORTAL')])
      .map((b) => b.type)).toEqual(['INTERNAL_PORTAL', 'PUBLIC_WEBSITE', 'LINKEDIN']);
  });
});

describe('channelNote', () => {
  it('distinguishes connected boards from manual ones', () => {
    expect(channelNote({ ...board('LINKEDIN'), status: 'connected' })).toBe('Posted automatically');
    expect(channelNote({ ...board('PNET'), status: 'disconnected' })).toMatch(/manual/);
  });
});
