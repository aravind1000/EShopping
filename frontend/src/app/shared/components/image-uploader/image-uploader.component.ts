import { Component, Input, Output, EventEmitter, OnDestroy, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { CloudinaryService } from '../../../core/services/cloudinary.service';
import { ToastService } from '../../../core/services/toast.service';
import { Subscription } from 'rxjs';

export interface UploadedImageItem {
  id: string;
  file?: File;
  previewUrl: string;
  cloudinaryUrl?: string;
  publicId?: string;
  isPrimary: boolean;
  progress: number;
  status: 'PENDING' | 'UPLOADING' | 'DONE' | 'ERROR';
  errorMessage?: string;
}

@Component({
  selector: 'app-image-uploader',
  standalone: true,
  imports: [CommonModule],
  template: `
    <div class="uploader-root">
      <!-- Drag and Drop Dropzone -->
      <div
        class="dropzone"
        [class.drag-over]="isDragOver()"
        (dragover)="onDragOver($event)"
        (dragleave)="onDragLeave($event)"
        (drop)="onDrop($event)"
        (click)="fileInput.click()"
        (keydown.enter)="fileInput.click(); $event.preventDefault()"
        (keydown.space)="fileInput.click(); $event.preventDefault()"
        tabindex="0" role="button" aria-label="Upload product images"
      >
        <input
          #fileInput
          type="file"
          multiple
          accept="image/png,image/jpeg,image/gif"
          (change)="onFileSelected($event)"
          style="display: none"
        />

        <div class="dropzone-content">
          <div class="upload-icon-circle">
            <svg width="28" height="28" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2">
              <path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4"></path>
              <polyline points="17 8 12 3 7 8"></polyline>
              <line x1="12" y1="3" x2="12" y2="15"></line>
            </svg>
          </div>
          <h4>Drop product images here, or <span class="browse-link">browse</span></h4>
          <p class="dropzone-hint">Supports PNG, JPEG, and GIF up to 5MB each and 16 megapixels. Upload multiple images.</p>
        </div>
      </div>

      <!-- Quick URL Input Strip -->
      <div class="url-bar-container">
        <div class="url-input-group">
          <span class="url-icon"><i class="bi bi-link-45deg"></i></span>
          <input
            #urlInput
            type="url"
            placeholder="Or paste direct image URL (e.g. https://images.unsplash.com/...)"
            class="url-input"
            (keydown.enter)="$event.preventDefault(); addByUrl(urlInput.value); urlInput.value = ''"
          />
          <button
            type="button"
            class="btn-add-url"
            (click)="addByUrl(urlInput.value); urlInput.value = ''"
          >
            <i class="bi bi-plus-lg me-1"></i> Add URL
          </button>
        </div>
      </div>

      <!-- Image Previews & Management Grid -->
      <div class="images-grid" *ngIf="images().length > 0">
        <div
          *ngFor="let item of images(); let i = index"
          class="image-item-card"
          [class.primary-card]="item.isPrimary"
        >
          <div class="img-preview-box">
            <img [src]="item.previewUrl" [alt]="'Image ' + (i + 1)" />

            <!-- Primary Badge -->
            <span class="primary-badge" *ngIf="item.isPrimary"><i class="bi bi-star-fill me-1"></i> Primary</span>

            <!-- Status Overlay -->
            <div class="status-overlay" *ngIf="item.status === 'UPLOADING'">
              <div class="progress-bar-wrap">
                <div class="progress-fill" [style.width.%]="item.progress"></div>
              </div>
              <span class="progress-text">{{ item.progress }}%</span>
            </div>

            <div class="status-overlay error-overlay" *ngIf="item.status === 'ERROR'">
              <span><i class="bi bi-exclamation-triangle-fill text-danger me-1"></i> Upload Failed</span>
              <small role="alert">{{ item.errorMessage }}</small>
              <button type="button" class="retry-btn" (click)="retryUpload(item)">Retry</button>
            </div>
          </div>

          <!-- Controls Strip -->
          <div class="image-controls">
            <button
              type="button"
              class="control-btn"
              [class.active-primary]="item.isPrimary"
              [disabled]="item.status !== 'DONE'"
              (click)="setPrimary(i)"
              title="Set as Primary Image"
            >
              <i class="bi bi-star-fill me-1"></i> {{ item.isPrimary ? 'Primary' : 'Make Primary' }}
            </button>

            <div class="order-btns">
              <button
                type="button"
                class="icon-btn"
                [disabled]="i === 0"
                (click)="moveImage(i, -1)"
                title="Move Left"
              >
                ◀
              </button>
              <button
                type="button"
                class="icon-btn"
                [disabled]="i === images().length - 1"
                (click)="moveImage(i, 1)"
                title="Move Right"
              >
                ▶
              </button>
              <button
                type="button"
                class="icon-btn remove-btn"
                (click)="removeImage(i)"
                title="Remove Image"
              >
                <i class="bi bi-trash3"></i>
              </button>
            </div>
          </div>
        </div>
      </div>
    </div>
  `,
  styles: [`
    .uploader-root {
      display: flex;
      flex-direction: column;
      gap: 1.25rem;
    }
    .dropzone {
      border: 2px dashed var(--primary-300);
      background: var(--primary-50);
      border-radius: var(--radius-xl);
      padding: 2.5rem 1.5rem;
      text-align: center;
      cursor: pointer;
      transition: all var(--transition-fast);
    }
    .dropzone:hover, .dropzone.drag-over {
      border-color: var(--primary-600);
      background: var(--primary-100);
      transform: scale(1.005);
    }
    .dropzone-content {
      display: flex;
      flex-direction: column;
      align-items: center;
      gap: 0.5rem;
    }
    .upload-icon-circle {
      width: 52px;
      height: 52px;
      background: #ffffff;
      border-radius: var(--radius-full);
      display: flex;
      align-items: center;
      justify-content: center;
      color: var(--primary-600);
      box-shadow: var(--shadow-sm);
    }
    .dropzone-content h4 {
      font-size: 1.05rem;
      font-weight: 700;
      color: var(--text-primary);
    }
    .browse-link {
      color: var(--primary-600);
      text-decoration: underline;
    }
    .dropzone-hint {
      font-size: 0.8125rem;
      color: var(--text-secondary);
    }

    .url-bar-container {
      display: flex;
      align-items: center;
      width: 100%;
    }
    .url-input-group {
      display: flex;
      align-items: center;
      width: 100%;
      background: #ffffff;
      border: 1px solid var(--border-subtle);
      border-radius: var(--radius-lg);
      padding: 0.35rem 0.5rem 0.35rem 0.85rem;
      gap: 0.5rem;
      transition: border-color var(--transition-fast);
    }
    .url-input-group:focus-within {
      border-color: var(--primary-600);
      box-shadow: 0 0 0 3px rgba(37, 99, 235, 0.1);
    }
    .url-icon {
      font-size: 1rem;
      color: var(--text-secondary);
    }
    .url-input {
      flex: 1;
      border: none;
      outline: none;
      font-size: 0.875rem;
      background: transparent;
      color: var(--text-primary);
    }
    .btn-add-url {
      background: var(--primary-50);
      color: var(--primary-700);
      border: 1px solid var(--primary-200);
      padding: 0.4rem 0.85rem;
      border-radius: var(--radius-md);
      font-size: 0.825rem;
      font-weight: 600;
      cursor: pointer;
      transition: all var(--transition-fast);
      white-space: nowrap;
    }
    .btn-add-url:hover {
      background: var(--primary-600);
      color: #ffffff;
      border-color: var(--primary-600);
    }

    .images-grid {
      display: grid;
      grid-template-columns: repeat(auto-fill, minmax(180px, 1fr));
      gap: 1rem;
    }
    .image-item-card {
      background: #ffffff;
      border: 1.5px solid var(--border-subtle);
      border-radius: var(--radius-lg);
      overflow: hidden;
      display: flex;
      flex-direction: column;
      box-shadow: var(--shadow-xs);
      transition: border-color 0.2s;
    }
    .image-item-card.primary-card {
      border-color: var(--accent-500);
      box-shadow: var(--shadow-glow-accent);
    }
    .img-preview-box {
      position: relative;
      width: 100%;
      padding-top: 100%;
      background: #f1f5f9;
    }
    .img-preview-box img {
      position: absolute;
      top: 0;
      left: 0;
      width: 100%;
      height: 100%;
      object-fit: cover;
    }
    .primary-badge {
      position: absolute;
      top: 0.5rem;
      left: 0.5rem;
      background: var(--accent-500);
      color: #ffffff;
      font-size: 0.7rem;
      font-weight: 800;
      padding: 0.2rem 0.5rem;
      border-radius: var(--radius-sm);
      box-shadow: var(--shadow-sm);
    }
    .status-overlay {
      position: absolute;
      inset: 0;
      background: rgba(15, 23, 42, 0.7);
      backdrop-filter: blur(2px);
      display: flex;
      flex-direction: column;
      align-items: center;
      justify-content: center;
      gap: 0.5rem;
      padding: 1rem;
      color: #ffffff;
    }
    .progress-bar-wrap {
      width: 80%;
      height: 6px;
      background: rgba(255, 255, 255, 0.3);
      border-radius: var(--radius-full);
      overflow: hidden;
    }
    .progress-fill {
      height: 100%;
      background: var(--primary-400);
      transition: width 0.2s;
    }
    .progress-text { font-size: 0.75rem; font-weight: 700; }
    .error-overlay { background: rgba(239, 68, 68, 0.85); font-size: 0.8rem; font-weight: 700; }
    .retry-btn {
      background: #ffffff;
      color: var(--danger-solid);
      border: none;
      padding: 0.25rem 0.65rem;
      border-radius: var(--radius-sm);
      font-size: 0.75rem;
      font-weight: 700;
      cursor: pointer;
    }

    .image-controls {
      padding: 0.5rem;
      display: flex;
      flex-direction: column;
      gap: 0.35rem;
      background: #ffffff;
    }
    .control-btn {
      width: 100%;
      background: var(--bg-subtle);
      border: 1px solid var(--border-subtle);
      font-size: 0.75rem;
      font-weight: 700;
      padding: 0.25rem;
      border-radius: var(--radius-sm);
      cursor: pointer;
      color: var(--text-secondary);
    }
    .control-btn.active-primary {
      background: var(--accent-50);
      border-color: var(--accent-300);
      color: var(--accent-700);
    }
    .order-btns {
      display: flex;
      justify-content: space-between;
      gap: 0.25rem;
    }
    .icon-btn {
      flex: 1;
      background: var(--bg-subtle);
      border: 1px solid var(--border-subtle);
      font-size: 0.7rem;
      padding: 0.2rem;
      border-radius: var(--radius-sm);
      cursor: pointer;
    }
    .icon-btn:disabled { opacity: 0.3; cursor: not-allowed; }
    .remove-btn:hover { background: var(--danger-bg); border-color: var(--danger-border); }
  `]
})
export class ImageUploaderComponent implements OnDestroy {
  @Input() folder = 'eshopping-zone/products';
  @Input() set initialImages(urls: string[] | undefined) {
    this.cancelUploads();
    this.releasePreviews();
    this.images.set((urls || []).map((url, index) => ({ id: `initial-${index}`, previewUrl: url,
      cloudinaryUrl: url, isPrimary: index === 0, progress: 100, status: 'DONE' })));
    this.emitChanges();
  }
  @Output() imagesChange = new EventEmitter<string[]>();
  @Output() primaryImageChange = new EventEmitter<string>();
  @Output() readyChange = new EventEmitter<boolean>();
  isDragOver = signal(false);
  images = signal<UploadedImageItem[]>([]);
  private readonly uploads = new Map<string, Subscription>();

  constructor(private cloudinaryService: CloudinaryService, private toast: ToastService) {}
  ngOnDestroy(): void { this.cancelUploads(); this.releasePreviews(); }
  onDragOver(event: DragEvent): void { event.preventDefault(); this.isDragOver.set(true); }
  onDragLeave(event: DragEvent): void { event.preventDefault(); this.isDragOver.set(false); }
  onDrop(event: DragEvent): void {
    event.preventDefault(); this.isDragOver.set(false);
    if (event.dataTransfer?.files) this.handleFiles(event.dataTransfer.files);
  }
  onFileSelected(event: Event): void {
    const input = event.target as HTMLInputElement;
    if (input.files) this.handleFiles(input.files);
    input.value = '';
  }

  private handleFiles(files: FileList): void {
    Array.from(files).forEach(file => {
      if (!['image/jpeg', 'image/png', 'image/gif'].includes(file.type)) {
        this.toast.error(`"${file.name}" must be a PNG, JPEG, or GIF image.`); return;
      }
      if (!file.size || file.size > 5 * 1024 * 1024) {
        this.toast.error(`"${file.name}" must be a nonempty image up to 5MB.`); return;
      }
      const item: UploadedImageItem = { id: crypto.randomUUID(), file, previewUrl: URL.createObjectURL(file),
        isPrimary: !this.images().some(image => image.isPrimary), progress: 0, status: 'PENDING' };
      this.images.update(images => [...images, item]);
      this.uploadItem(item);
    });
  }

  private uploadItem(item: UploadedImageItem): void {
    if (!item.file || !this.images().some(image => image.id === item.id)) return;
    this.uploads.get(item.id)?.unsubscribe();
    this.patchItem(item.id, { status: 'UPLOADING', progress: 0, errorMessage: undefined });
    const subscription = this.cloudinaryService.uploadImage(item.file, this.folder).subscribe({
      next: progress => {
        if (progress.state === 'DONE' && progress.url) {
          this.patchItem(item.id, { status: 'DONE', progress: 100, cloudinaryUrl: progress.url, publicId: progress.publicId });
        } else if (progress.state === 'ERROR') {
          this.failUpload(item.id, progress.error || 'Image upload failed. Retry or remove this image.');
        } else {
          this.patchItem(item.id, { status: 'UPLOADING', progress: progress.progress });
        }
      },
      error: () => this.failUpload(item.id, 'Image upload failed. Retry, or remove it and add an image URL.')
    });
    this.uploads.set(item.id, subscription);
  }

  private failUpload(id: string, message: string): void {
    this.patchItem(id, { status: 'ERROR', cloudinaryUrl: undefined, errorMessage: message });
    this.toast.error(message);
  }
  private patchItem(id: string, change: Partial<UploadedImageItem>): void {
    this.images.update(images => images.map(image => image.id === id ? { ...image, ...change } : image));
    this.emitChanges();
  }

  addByUrl(value: string): void {
    const url = value.trim();
    if (!url) return;
    try {
      const parsed = new URL(url);
      if (!['http:', 'https:'].includes(parsed.protocol) || !parsed.hostname || parsed.username || parsed.password) throw new Error();
    } catch { this.toast.error('Enter a valid image URL starting with http:// or https://.'); return; }
    if (this.images().some(image => image.cloudinaryUrl === url)) return;
    this.images.update(images => [...images, { id: crypto.randomUUID(), previewUrl: url, cloudinaryUrl: url,
      isPrimary: !images.some(image => image.isPrimary), progress: 100, status: 'DONE' }]);
    this.emitChanges();
  }
  retryUpload(item: UploadedImageItem): void { if (item.status === 'ERROR') this.uploadItem(item); }
  setPrimary(index: number): void {
    if (this.images()[index]?.status !== 'DONE') return;
    this.images.update(images => images.map((image, current) => ({ ...image, isPrimary: current === index })));
    this.emitChanges();
  }
  moveImage(index: number, direction: number): void {
    const images = [...this.images()];
    const target = index + direction;
    if (target < 0 || target >= images.length) return;
    [images[index], images[target]] = [images[target], images[index]];
    this.images.set(images); this.emitChanges();
  }
  removeImage(index: number): void {
    const removed = this.images()[index];
    if (!removed) return;
    this.uploads.get(removed.id)?.unsubscribe();
    this.uploads.delete(removed.id);
    if (removed.previewUrl.startsWith('blob:')) URL.revokeObjectURL(removed.previewUrl);
    const images = this.images().filter((_, current) => current !== index);
    if (images.length && !images.some(image => image.isPrimary)) images[0] = { ...images[0], isPrimary: true };
    this.images.set(images); this.emitChanges();
  }
  private emitChanges(): void {
    const done = this.images().filter(image => image.status === 'DONE' && image.cloudinaryUrl);
    this.imagesChange.emit(done.map(image => image.cloudinaryUrl!));
    this.primaryImageChange.emit((done.find(image => image.isPrimary) || done[0])?.cloudinaryUrl || '');
    this.readyChange.emit(this.images().every(image => image.status === 'DONE'));
  }
  private cancelUploads(): void { this.uploads.forEach(upload => upload.unsubscribe()); this.uploads.clear(); }
  private releasePreviews(): void {
    this.images().forEach(image => { if (image.previewUrl.startsWith('blob:')) URL.revokeObjectURL(image.previewUrl); });
  }
}
