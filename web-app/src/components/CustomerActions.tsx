import { useState, useRef, useEffect } from 'react';
import { Pencil, Share2 } from 'lucide-react';
import { CustomerSummary } from '../types/models';
import { getAllSettlementHistory, renameCustomer } from '../services/firebaseRepository';
import { balanceText, downloadReport, reportPages, statementRows } from '../utils/statementGenerator';
import { useApp } from '../context/AppContext';

export default function CustomerActions({ customer }: { customer: CustomerSummary }) {
  const { user, settings } = useApp();
  const [mode, setMode] = useState<'rename' | 'share' | 'text' | 'images' | null>(null);
  const [name, setName] = useState('');
  const [text, setText] = useState('');
  const [images, setImages] = useState<File[]>([]);
  const [message, setMessage] = useState('');
  const [busy, setBusy] = useState(false);
  const dialog = useRef<HTMLDialogElement>(null);
  const mounted = useRef(true);
  useEffect(() => {
    mounted.current = true;
    return () => { mounted.current = false; };
  }, []);

  function open(next: 'rename' | 'share') {
    setName(customer.name);
    setMessage('');
    setMode(next);
    dialog.current?.showModal();
  }

  async function perform(action: () => Promise<void>) {
    setMessage('');
    setBusy(true);
    try {
      await action();
    } catch (error) {
      if (!(error instanceof DOMException && error.name === 'AbortError')) {
        setMessage(error instanceof Error ? error.message : 'Could not finish. Please try again.');
      }
    } finally {
      setBusy(false);
    }
  }

  async function prepare(image: boolean) {
    if (!user) return;
    const history = await getAllSettlementHistory(user.uid, customer.transactions);
    if (!mounted.current) return;
    const rows = statementRows(customer, history);
    const dark = settings.themeMode === 'DARK';
    if (!image) return downloadReport(rows, dark, 'statement');
    const files: File[] = [];
    for await (const page of reportPages(rows, dark, true)) {
      const blob = await new Promise<Blob>((resolve, reject) => page.toBlob(value =>
        value ? resolve(value) : reject(new Error('Unable to create this image.')), 'image/png'));
      files.push(new File([blob], 'statement-' + (files.length + 1) + '.png', { type: blob.type }));
    }
    setImages(files);
    setMode('images');
  }

  return <>
    <button className="btn btn-outline btn-sm" onClick={() => open('rename')}><Pencil size={15}/>Edit name</button>
    <button className="btn btn-outline btn-sm" onClick={() => open('share')}><Share2 size={15}/>Share</button>
    <dialog ref={dialog} className="customer-dialog" aria-label="Customer actions"
      onCancel={event => { if (busy) event.preventDefault(); }}
      onClose={() => { setMode(null); setImages([]); setText(''); }}>
      {mode === 'rename' && <form onSubmit={event => {
        event.preventDefault();
        if (!user || busy) return;
        void perform(async () => {
          await renameCustomer(user.uid, customer.id, customer.name, name);
          dialog.current?.close();
        });
      }}>
        <h3>Edit customer name</h3>
        <input className="form-input" aria-label="Customer name" value={name} onChange={e => setName(e.target.value)} required />
        <button className="btn btn-primary" disabled={busy || !name.trim() || customer.name === name.trim()}>Save name</button>
      </form>}
      {mode === 'share' && <>
        <h3>Share</h3>
        <button disabled={busy} className="btn btn-outline" onClick={() => { setText(balanceText(customer)); setMode('text'); }}>Share balance as text</button>
        <button disabled={busy} className="btn btn-outline" onClick={() => perform(() => prepare(true))}>Share statement as image</button>
        <button disabled={busy} className="btn btn-outline" onClick={() => perform(() => prepare(false))}>Download statement PDF</button>
      </>}
      {mode === 'text' && <>
        <h3>Balance preview</h3>
        <p style={{ whiteSpace: 'pre-wrap' }}>{text}</p>
        {typeof navigator.share === 'function' && <button className="btn btn-primary" disabled={busy}
          onClick={() => perform(async () => { await navigator.share({ text }); dialog.current?.close(); })}>Share</button>}
        <button className="btn btn-outline" disabled={busy} onClick={() => perform(async () => {
          await navigator.clipboard.writeText(text);
          setMessage('Copied.');
        })}>Copy text</button>
      </>}
      {mode === 'images' && <>
        <h3>Statement images</h3>
        {navigator.canShare?.({ files: images }) && <button className="btn btn-primary" disabled={busy}
          onClick={() => perform(() => navigator.share({ files: images }))}>Share images</button>}
        {images.map(file => <ImageDownload key={file.name} file={file} />)}
      </>}
      {busy && <progress aria-label="Working" />}
      {message && <p role="status">{message}</p>}
      <button className="btn btn-ghost" disabled={busy} onClick={() => dialog.current?.close()}>Cancel</button>
    </dialog>
  </>;
}

function ImageDownload({ file }: { file: File }) {
  const [url, setUrl] = useState('');
  useEffect(() => {
    const src = URL.createObjectURL(file);
    setUrl(src);
    return () => URL.revokeObjectURL(src);
  }, [file]);
  return <a className="btn btn-outline" href={url} download={file.name}>Download {file.name}</a>;
}
