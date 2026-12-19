import fs from 'fs';
import path from 'path';

const PAGE = path.join(process.cwd(), 'src', 'app', '(app)', 'candidate', 'profile', 'page.tsx');

describe('candidate profile — controls that do nothing are not shown', () => {
  it('offers no profile photo button', () => {
    // A camera button on the avatar, shown in edit mode, with no handler. Applicant records hold no
    // photo and the application form does not ask for one, so there was nothing for it to do.
    const text = fs.readFileSync(PAGE, 'utf8');
    expect(text).not.toContain('CameraIcon');
    expect(text).not.toContain('profileImage');
  });
});
