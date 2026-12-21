import ClientPage from './ClientPage';

// Static export: every /reference-check/<token> URL is served the same prebuilt
// shell (rewritten by CloudFront to /reference-check/_.html — see
// ShumelaHireFrontendStack's ReferenceCheckRewriteFunction), so there is exactly
// one real build-time param. ClientPage reads the actual token client-side from
// the URL, same technique as /apply/[requisitionId].
export function generateStaticParams() {
  return [{ token: '_' }];
}

export default function Page() {
  return <ClientPage />;
}
