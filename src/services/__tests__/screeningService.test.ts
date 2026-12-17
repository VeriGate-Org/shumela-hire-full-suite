import { screeningService } from '../screeningService';

const apiFetch = jest.fn();
jest.mock('@/lib/api-fetch', () => ({
  apiFetch: (...args: unknown[]) => apiFetch(...args),
}));

/**
 * Register #44: the export endpoint is bearer-token authenticated, so the download has to go
 * through a fetch-and-blob-URL dance rather than a plain anchor href — this pins the two pieces
 * that are actually this function's own logic (the request made, and the filename parsed out of
 * the response), not the blob/anchor plumbing copied from the existing precedent.
 */
describe('screeningService.downloadAnswersCsv', () => {
  const realCreateObjectURL = window.URL.createObjectURL;
  const realRevokeObjectURL = window.URL.revokeObjectURL;

  beforeEach(() => {
    apiFetch.mockReset();
    window.URL.createObjectURL = jest.fn(() => 'blob:mock-url');
    window.URL.revokeObjectURL = jest.fn();
  });

  afterAll(() => {
    window.URL.createObjectURL = realCreateObjectURL;
    window.URL.revokeObjectURL = realRevokeObjectURL;
  });

  it('asks for the export endpoint for the given job posting', async () => {
    apiFetch.mockResolvedValue({
      ok: true,
      headers: new Headers({ 'Content-Disposition': 'attachment; filename=screening-answers-jp-1.csv' }),
      blob: async () => new Blob(['csv'], { type: 'text/csv' }),
    });

    await screeningService.downloadAnswersCsv('jp-1');

    expect(apiFetch).toHaveBeenCalledWith('/api/screening/questions/job-posting/jp-1/export');
  });

  it('names the downloaded file from the Content-Disposition header', async () => {
    apiFetch.mockResolvedValue({
      ok: true,
      headers: new Headers({ 'Content-Disposition': 'attachment; filename=screening-answers-jp-1-20261217.csv' }),
      blob: async () => new Blob(['csv'], { type: 'text/csv' }),
    });

    let capturedDownload = '';
    const realCreateElement = document.createElement.bind(document);
    jest.spyOn(document, 'createElement').mockImplementation((tag: string) => {
      const el = realCreateElement(tag);
      if (tag === 'a') {
        Object.defineProperty(el, 'download', {
          set: (v: string) => { capturedDownload = v; },
          get: () => capturedDownload,
        });
        (el as HTMLAnchorElement).click = jest.fn();
      }
      return el;
    });

    await screeningService.downloadAnswersCsv('jp-1');

    expect(capturedDownload).toBe('screening-answers-jp-1-20261217.csv');
    jest.restoreAllMocks();
  });

  it('falls back to a generic filename when the header is missing', async () => {
    apiFetch.mockResolvedValue({
      ok: true,
      headers: new Headers(),
      blob: async () => new Blob(['csv'], { type: 'text/csv' }),
    });

    let capturedDownload = '';
    const realCreateElement = document.createElement.bind(document);
    jest.spyOn(document, 'createElement').mockImplementation((tag: string) => {
      const el = realCreateElement(tag);
      if (tag === 'a') {
        Object.defineProperty(el, 'download', {
          set: (v: string) => { capturedDownload = v; },
          get: () => capturedDownload,
        });
        (el as HTMLAnchorElement).click = jest.fn();
      }
      return el;
    });

    await screeningService.downloadAnswersCsv('jp-1');

    expect(capturedDownload).toBe('screening-answers-jp-1.csv');
    jest.restoreAllMocks();
  });

  it('throws rather than silently failing when the export is refused', async () => {
    apiFetch.mockResolvedValue({ ok: false, headers: new Headers(), blob: async () => new Blob() });

    await expect(screeningService.downloadAnswersCsv('jp-1')).rejects.toThrow();
  });
});
