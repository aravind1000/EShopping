import { Injectable } from '@angular/core';
import { HttpClient, HttpEvent, HttpEventType, HttpRequest } from '@angular/common/http';
import { Observable, map, throwError } from 'rxjs';
import { environment } from '../../../environments/environment';

export interface UploadProgress {
  state: 'PENDING' | 'UPLOADING' | 'DONE' | 'ERROR';
  progress: number;
  url?: string;
  publicId?: string;
  error?: string;
}

@Injectable({
  providedIn: 'root'
})
export class CloudinaryService {
  private readonly apiBaseUrl = environment.apiBaseUrl.replace(/\/+$/, '');
  private readonly uploadUrl = `${this.apiBaseUrl}/api/v1/products/images`;

  constructor(private http: HttpClient) {}

  uploadImage(file: File, _folder: string = 'eshopping-zone/products'): Observable<UploadProgress> {
    if (!['image/png', 'image/jpeg', 'image/gif'].includes(file.type) || !file.size || file.size > 5 * 1024 * 1024) {
      return throwError(() => new Error('Choose a nonempty PNG, JPEG, or GIF image up to 5MB.'));
    }
    const formData = new FormData();
    formData.append('file', file);

    const req = new HttpRequest('POST', this.uploadUrl, formData, {
      reportProgress: true
    });

    return this.http.request<any>(req).pipe(
      map((event: HttpEvent<any>): UploadProgress => {
        switch (event.type) {
          case HttpEventType.Sent:
            return { state: 'UPLOADING', progress: 0 };
          case HttpEventType.UploadProgress:
            const percent = event.total ? Math.round((100 * event.loaded) / event.total) : 50;
            return { state: 'UPLOADING', progress: percent };
          case HttpEventType.Response:
            const res = event.body;
            const imagePath = typeof res?.url === 'string' &&
              /^\/api\/v1\/products\/images\/[a-f\d]{8}-[a-f\d]{4}-[a-f\d]{4}-[a-f\d]{4}-[a-f\d]{12}\.(png|jpg|gif)$/i.test(res.url);
            if (!imagePath) {
              throw new Error('The image upload did not return a valid stored image URL.');
            }
            return {
              state: 'DONE',
              progress: 100,
              url: `${this.apiBaseUrl}${res.url}`,
              publicId: res?.public_id
            };
          default:
            return { state: 'PENDING', progress: 0 };
        }
      })
    );
  }

  getOptimizedUrl(url: string | undefined, width: number = 400, height: number = 400): string {
    if (!url) return '/assets/images/placeholder.png';
    if (!url.includes('cloudinary.com')) return url;

    // Inject Cloudinary transformations (auto format, auto quality, crop fill)
    const uploadIndex = url.indexOf('/upload/');
    if (uploadIndex === -1) return url;

    const prefix = url.substring(0, uploadIndex + 8);
    const suffix = url.substring(uploadIndex + 8);
    const transform = `c_fill,w_${width},h_${height},q_auto,f_auto/`;
    return prefix + transform + suffix;
  }
}
