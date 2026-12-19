import IDCCareersHeader from '@/components/jobs/IDCCareersHeader';
import IDCCareersFooter from '@/components/jobs/IDCCareersFooter';

/** The public application form sits in the careers site, like the job pages it is reached from. */
export default function ApplyLayout({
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
