import { Subject, of } from 'rxjs';
import { CloudinaryService, UploadProgress } from '../../../core/services/cloudinary.service';
import { ToastService } from '../../../core/services/toast.service';
import { ImageUploaderComponent } from './image-uploader.component';

describe('Product image uploader', () => {
  let upload: jasmine.SpyObj<CloudinaryService>;
  let toast: jasmine.SpyObj<ToastService>;
  let component: ImageUploaderComponent;
  let progress: Subject<UploadProgress>;
  beforeEach(() => {
    upload = jasmine.createSpyObj('CloudinaryService', ['uploadImage']);
    toast = jasmine.createSpyObj('ToastService', ['success', 'error']);
    progress = new Subject<UploadProgress>(); upload.uploadImage.and.returnValue(progress);
    spyOn(URL, 'createObjectURL').and.returnValue('blob:test-preview'); spyOn(URL, 'revokeObjectURL');
    component = new ImageUploaderComponent(upload, toast);
  });
  afterEach(() => component.ngOnDestroy());
  function selectFile(): void {
    component.onFileSelected({ target: { files: [new File(['image'], 'image.png', { type: 'image/png' })], value: 'image.png' } } as unknown as Event);
  }
  it('never persists a preview and leaves failed uploads available for retry', () => {
    const urls = jasmine.createSpy('urls'); const ready = jasmine.createSpy('ready');
    component.imagesChange.subscribe(urls); component.readyChange.subscribe(ready); selectFile();
    expect(urls).toHaveBeenCalledWith([]); expect(ready).toHaveBeenCalledWith(false);
    progress.error(new Error('Provider offline'));
    expect(component.images()[0].status).toBe('ERROR'); expect(urls.calls.mostRecent().args[0]).toEqual([]);
    expect(toast.success).not.toHaveBeenCalled();
    upload.uploadImage.and.returnValue(of({ state: 'DONE', progress: 100, url: 'https://example.test/upload.jpg' }));
    component.retryUpload(component.images()[0]);
    expect(component.images()[0].status).toBe('DONE');
    expect(urls.calls.mostRecent().args[0]).toEqual(['https://example.test/upload.jpg']); expect(ready.calls.mostRecent().args[0]).toBeTrue();
  });
  it('retains upload completion after primary selection and reordering replace image objects', () => {
    selectFile(); component.addByUrl('https://example.test/existing.jpg'); component.setPrimary(1); component.moveImage(0, 1);
    progress.next({ state: 'DONE', progress: 100, url: 'https://example.test/upload.jpg' });
    expect(component.images().find(image => image.file)?.cloudinaryUrl).toBe('https://example.test/upload.jpg');
    expect(component.images().every(image => image.status === 'DONE')).toBeTrue();
  });
  it('clears the last primary URL, cancels removed uploads, and releases the preview', () => {
    const primary = jasmine.createSpy('primary'); component.primaryImageChange.subscribe(primary);
    selectFile(); component.removeImage(0);
    expect(primary.calls.mostRecent().args[0]).toBe(''); expect(progress.observed).toBeFalse();
    expect(URL.revokeObjectURL).toHaveBeenCalledWith('blob:test-preview');
  });
  it('rejects data and non-web URLs', () => {
    component.addByUrl('data:image/png;base64,abcd'); component.addByUrl('javascript:alert(1)');
    expect(component.images()).toEqual([]); expect(toast.error).toHaveBeenCalledTimes(2);
  });
  it('accepts GIF uploads and rejects unsupported, empty, and oversized files', () => {
    const files = [new File(['gif'], 'image.gif', { type: 'image/gif' }),
      new File(['webp'], 'image.webp', { type: 'image/webp' }),
      new File([], 'empty.png', { type: 'image/png' }),
      new File([new Uint8Array(5 * 1024 * 1024 + 1)], 'large.jpg', { type: 'image/jpeg' })];
    component.onFileSelected({ target: { files, value: 'images' } } as unknown as Event);
    expect(upload.uploadImage).toHaveBeenCalledTimes(1);
    expect(upload.uploadImage.calls.mostRecent().args[0].name).toBe('image.gif');
    expect(component.images().length).toBe(1);
    expect(toast.error).toHaveBeenCalledTimes(3);
  });
});
