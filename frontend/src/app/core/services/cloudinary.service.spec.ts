import { TestBed } from '@angular/core/testing';
import { HttpEventType, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { CloudinaryService, UploadProgress } from './cloudinary.service';
import { environment } from '../../../environments/environment';

describe('Product image upload service', () => {
  const imageId = 'b5025a27-cb04-4112-902a-63a5413e6412';
  const path = `/api/v1/products/images/${imageId}.png`;
  const endpoint = `${environment.apiBaseUrl}/api/v1/products/images`;
  let service: CloudinaryService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    service = TestBed.inject(CloudinaryService);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  function image(): File { return new File(['image'], 'product.png', { type: 'image/png' }); }

  it('uploads the file to the local API, reports progress, and resolves the public image URL', () => {
    const file = image();
    const progress: UploadProgress[] = [];
    service.uploadImage(file).subscribe(value => progress.push(value));
    const request = http.expectOne(endpoint);
    expect(request.request.method).toBe('POST');
    expect(request.request.reportProgress).toBeTrue();
    expect(request.request.body instanceof FormData).toBeTrue();
    expect(request.request.body.get('file')).toEqual(file);
    expect(request.request.body.has('upload_preset')).toBeFalse();
    request.event({ type: HttpEventType.UploadProgress, loaded: 50, total: 100 });
    expect(progress[progress.length - 1]).toEqual({ state: 'UPLOADING', progress: 50 });
    request.flush({ url: path, public_id: imageId });
    expect(progress[progress.length - 1]).toEqual({ state: 'DONE', progress: 100,
      url: `${environment.apiBaseUrl}${path}`, publicId: imageId });
  });

  for (const url of ['data:image/png;base64,abcd', 'https://example.test/image.png',
    '/api/v1/products/images/../private.png', `/api/v1/products/images/${imageId}.svg`, undefined]) {
    it(`rejects an invalid stored image URL: ${url}`, () => {
      const completed = jasmine.createSpy('completed');
      const failed = jasmine.createSpy('failed');
      service.uploadImage(image()).subscribe({ next: value => { if (value.state === 'DONE') completed(); }, error: failed });
      http.expectOne(endpoint).flush({ url });
      expect(completed).not.toHaveBeenCalled();
      expect(failed).toHaveBeenCalled();
    });
  }

  it('propagates upload failures without fabricating a successful image URL', () => {
    const completed = jasmine.createSpy('completed');
    const failed = jasmine.createSpy('failed');
    service.uploadImage(image()).subscribe({ next: value => { if (value.state === 'DONE') completed(); }, error: failed });
    http.expectOne(endpoint).flush({ message: 'Image validation failed' }, { status: 400, statusText: 'Bad Request' });
    expect(completed).not.toHaveBeenCalled();
    expect(failed).toHaveBeenCalled();
  });

  it('rejects unsupported, empty, and oversized files before sending a request', () => {
    const files = [new File(['image'], 'product.webp', { type: 'image/webp' }),
      new File([], 'empty.png', { type: 'image/png' }),
      new File([new Uint8Array(5 * 1024 * 1024 + 1)], 'large.png', { type: 'image/png' })];
    files.forEach(file => {
      const failed = jasmine.createSpy('failed');
      service.uploadImage(file).subscribe({ error: failed });
      expect(failed).toHaveBeenCalled();
    });
    http.expectNone(endpoint);
  });
});
