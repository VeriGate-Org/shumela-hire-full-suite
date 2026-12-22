import IDCCareersHeader from '@/components/jobs/IDCCareersHeader';
import IDCCareersFooter from '@/components/jobs/IDCCareersFooter';

/** Dual-branded like /apply and /jobs: the referee is IDC's guest, not ShumelaHire's — see
 *  IDCCareersFooter's "Powered by ShumelaHire" line for the secondary brand. */
export default function ReferenceCheckLayout({
  children,
}: Readonly<{
  children: React.ReactNode;
}>) {
  return (
    <div className="min-h-screen flex flex-col bg-[#F8FAFC] dark:bg-background">
      <IDCCareersHeader />
      <main className="flex-1">{children}</main>
      <IDCCareersFooter />
    </div>
  );
}
