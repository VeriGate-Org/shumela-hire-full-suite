import { apiFetch } from '@/lib/api-fetch';
import { DocumentLibraryItem, DocumentLibraryCategory } from '@/types/documentLibrary';

export const documentLibraryService = {
  async upload(title: string, description: string | undefined, category: DocumentLibraryCategory, file: File): Promise<DocumentLibraryItem> {
    const formData = new FormData();
    formData.append('file', file);
    formData.append('title', title);
    if (description) formData.append('description', description);
    formData.append('category', category);

    const response = await apiFetch('/api/document-library', { method: 'POST', body: formData });
    if (!response.ok) throw new Error('Failed to upload document');
    return response.json();
  },

  async uploadNewVersion(id: string, file: File): Promise<DocumentLibraryItem> {
    const formData = new FormData();
    formData.append('file', file);

    const response = await apiFetch(`/api/document-library/${id}/new-version`, { method: 'POST', body: formData });
    if (!response.ok) throw new Error('Failed to upload new version');
    return response.json();
  },

  async getAll(category: DocumentLibraryCategory): Promise<DocumentLibraryItem[]> {
    const response = await apiFetch(`/api/document-library?category=${category}`);
    if (!response.ok) return [];
    return response.json();
  },

  async getById(id: string): Promise<DocumentLibraryItem | null> {
    const response = await apiFetch(`/api/document-library/${id}`);
    if (!response.ok) return null;
    return response.json();
  },

  async getDownloadUrl(id: string): Promise<string> {
    const response = await apiFetch(`/api/document-library/${id}/download`);
    if (!response.ok) throw new Error('Failed to get download link');
    const body = await response.json();
    return body.url;
  },

  async deactivate(id: string): Promise<void> {
    const response = await apiFetch(`/api/document-library/${id}/deactivate`, { method: 'POST' });
    if (!response.ok) throw new Error('Failed to deactivate document');
  },
};
