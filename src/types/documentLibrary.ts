export type DocumentLibraryCategory = 'INTERVIEW_GUIDE' | 'OTHER';

export interface DocumentLibraryItem {
  id: string;
  title: string;
  description?: string;
  category: DocumentLibraryCategory;
  filename: string;
  storageKey: string;
  fileSize?: number;
  contentType?: string;
  version: number;
  isActive: boolean;
  uploadedBy?: string;
  createdAt: string;
  updatedAt?: string;
}
