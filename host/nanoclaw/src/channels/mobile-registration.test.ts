/**
 * Integration test for the mobile channel's self-registration import in the
 * `src/channels/index.ts` barrel — see matrix-registration.test.ts for the
 * full rationale (importing the real barrel, not a structural line check).
 */
import { describe, it, expect } from 'vitest';

import { getRegisteredChannelNames } from './channel-registry.js';
import './index.js'; // the real barrel — triggers every channel's self-registration

describe('mobile channel registration', () => {
  it('registers mobile via the channel barrel', () => {
    expect(getRegisteredChannelNames()).toContain('mobile');
  });
});
