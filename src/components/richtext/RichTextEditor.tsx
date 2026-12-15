'use client';

import React, { useEffect } from 'react';
import { useEditor, EditorContent } from '@tiptap/react';
import { Document } from '@tiptap/extension-document';
import { Paragraph } from '@tiptap/extension-paragraph';
import { Text } from '@tiptap/extension-text';
import { Bold } from '@tiptap/extension-bold';
import { Italic } from '@tiptap/extension-italic';
import { BulletList } from '@tiptap/extension-bullet-list';
import { OrderedList } from '@tiptap/extension-ordered-list';
import { ListItem } from '@tiptap/extension-list-item';
import { History } from '@tiptap/extension-history';
import { HardBreak } from '@tiptap/extension-hard-break';
import { Bold as BoldIcon, Italic as ItalicIcon, List as ListIcon, ListOrdered, Undo2, Redo2 } from 'lucide-react';
import { sanitizeHtmlForRender, wrapLegacyPlainText } from '@/lib/richText';

interface RichTextEditorProps {
  id?: string;
  value: string;
  onChange: (html: string) => void;
  placeholder?: string;
  disabled?: boolean;
  /** Matches the error/default textarea border styling used alongside this component. */
  hasError?: boolean;
  'aria-required'?: boolean;
  'aria-invalid'?: boolean;
}

const EXTENSIONS = [
  Document,
  Paragraph,
  Text,
  Bold,
  Italic,
  BulletList,
  OrderedList,
  ListItem,
  History,
  HardBreak,
];

const toolbarButtonClass = (active: boolean) =>
  `p-1.5 rounded-[2px] transition-colors ${
    active ? 'bg-primary/10 text-primary' : 'text-gray-500 hover:bg-gray-100 dark:hover:bg-gray-800'
  }`;

export default function RichTextEditor({
  id,
  value,
  onChange,
  placeholder,
  disabled,
  hasError,
  'aria-required': ariaRequired,
  'aria-invalid': ariaInvalid,
}: RichTextEditorProps) {
  const editor = useEditor({
    extensions: EXTENSIONS,
    content: wrapLegacyPlainText(value),
    editable: !disabled,
    immediatelyRender: false,
    editorProps: {
      attributes: {
        id: id || '',
        class: 'prose prose-sm max-w-none min-h-[8rem] px-3 py-2 text-sm focus:outline-none',
        ...(placeholder ? { 'data-placeholder': placeholder } : {}),
        ...(ariaRequired ? { 'aria-required': 'true' } : {}),
        ...(ariaInvalid ? { 'aria-invalid': 'true' } : {}),
      },
    },
    onUpdate: ({ editor }) => {
      onChange(sanitizeHtmlForRender(editor.getHTML()));
    },
  });

  // Keep the editor in sync when the caller resets form state (e.g. loading a record, discarding
  // a draft) without going through onChange — a plain prop diff, not every keystroke.
  useEffect(() => {
    if (!editor) return;
    const normalized = wrapLegacyPlainText(value);
    if (normalized !== editor.getHTML()) {
      editor.commands.setContent(normalized, { emitUpdate: false });
    }
  }, [value, editor]);

  useEffect(() => {
    editor?.setEditable(!disabled);
  }, [disabled, editor]);

  if (!editor) return null;

  return (
    <div
      className={`border rounded-[2px] bg-white dark:bg-charcoal ${
        hasError
          ? 'border-red-300 dark:border-red-500'
          : 'border-gray-200 dark:border-gray-700 focus-within:ring-2 focus-within:ring-primary/30 focus-within:border-primary'
      }`}
    >
      <div className="flex items-center gap-1 px-2 py-1.5 border-b border-gray-200 dark:border-gray-700">
        <button
          type="button"
          aria-label="Bold"
          aria-pressed={editor.isActive('bold')}
          disabled={disabled}
          onClick={() => editor.chain().focus().toggleBold().run()}
          className={toolbarButtonClass(editor.isActive('bold'))}
        >
          <BoldIcon className="w-3.5 h-3.5" />
        </button>
        <button
          type="button"
          aria-label="Italic"
          aria-pressed={editor.isActive('italic')}
          disabled={disabled}
          onClick={() => editor.chain().focus().toggleItalic().run()}
          className={toolbarButtonClass(editor.isActive('italic'))}
        >
          <ItalicIcon className="w-3.5 h-3.5" />
        </button>
        <span className="w-px h-4 bg-gray-200 dark:bg-gray-700 mx-1" />
        <button
          type="button"
          aria-label="Bullet list"
          aria-pressed={editor.isActive('bulletList')}
          disabled={disabled}
          onClick={() => editor.chain().focus().toggleBulletList().run()}
          className={toolbarButtonClass(editor.isActive('bulletList'))}
        >
          <ListIcon className="w-3.5 h-3.5" />
        </button>
        <button
          type="button"
          aria-label="Numbered list"
          aria-pressed={editor.isActive('orderedList')}
          disabled={disabled}
          onClick={() => editor.chain().focus().toggleOrderedList().run()}
          className={toolbarButtonClass(editor.isActive('orderedList'))}
        >
          <ListOrdered className="w-3.5 h-3.5" />
        </button>
        <span className="w-px h-4 bg-gray-200 dark:bg-gray-700 mx-1" />
        <button
          type="button"
          aria-label="Undo"
          disabled={disabled || !editor.can().undo()}
          onClick={() => editor.chain().focus().undo().run()}
          className={toolbarButtonClass(false)}
        >
          <Undo2 className="w-3.5 h-3.5" />
        </button>
        <button
          type="button"
          aria-label="Redo"
          disabled={disabled || !editor.can().redo()}
          onClick={() => editor.chain().focus().redo().run()}
          className={toolbarButtonClass(false)}
        >
          <Redo2 className="w-3.5 h-3.5" />
        </button>
      </div>
      <EditorContent editor={editor} />
    </div>
  );
}
