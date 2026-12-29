import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ProfileService } from './profile.service';
import { NotificationService } from './notification.service';
import { ToastService } from './toast.service';
import { AuthService } from '../auth/auth.service';
import { environment } from '../../../environments/environment';

describe('Merchant account persistence', () => {
  let http: HttpTestingController;
  let profile: ProfileService;
  let notifications: NotificationService;
  let toast: jasmine.SpyObj<ToastService>;
  const root = environment.apiBaseUrl + '/api/v1';
  let currentUser: any;
  beforeEach(() => {
    currentUser={id:7,username:'merchant',email:'merchant@example.invalid',role:'MERCHANT'};
    toast = jasmine.createSpyObj('ToastService', ['success', 'error', 'info']);
    TestBed.configureTestingModule({providers: [provideHttpClient(), provideHttpClientTesting(),
      {provide:ToastService,useValue:toast}, {provide:AuthService,useValue:{currentUser:()=>currentUser}}]});
    http = TestBed.inject(HttpTestingController);
    profile = TestBed.inject(ProfileService);
    notifications = TestBed.inject(NotificationService);
  });
  afterEach(() => http.verify());

  it('saves a profile with blank optional fields using valid backend JSON', () => {
    let saved: any;
    profile.updateProfile({fullName:' Merchant Store ',phoneNumber:'',dateOfBirth:'',gender:''}).subscribe(value=>saved=value);
    const request=http.expectOne(root+'/profiles/me');
    expect(request.request.method).toBe('PUT');
    expect(request.request.body).toEqual({fullName:'Merchant Store',phoneNumber:'',dateOfBirth:null,gender:''});
    request.flush({id:55,userId:7,fullName:'Merchant Store'});
    expect(saved.id).toBe(55);
  });

  it('does not report success or invent a profile after a failed save', () => {
    let error: any;
    profile.updateProfile({fullName:'Store'}).subscribe({error:value=>error=value});
    http.expectOne(root+'/profiles/me').flush({message:'Profile rejected'},{status:400,statusText:'Bad Request'});
    expect(error.status).toBe(400);expect(toast.success).not.toHaveBeenCalled();expect(toast.error).toHaveBeenCalledWith('Profile rejected');
  });

  it('does not turn failed address creation into a browser-only saved address', () => {
    let failed=false;
    profile.addAddress({streetAddress:'Store',city:'City',state:'State',country:'India',postalCode:'560001'}).subscribe({error:()=>failed=true});
    http.expectOne(root+'/profiles/addresses').flush({}, {status:503,statusText:'Unavailable'});
    expect(failed).toBeTrue();expect(toast.success).not.toHaveBeenCalled();
  });

  function inbox(): void {
    notifications.getMyNotifications(1,10,'ORDER').subscribe(page=>{
      expect(page.number).toBe(1);expect(page.totalElements).toBe(21);expect(page.content.length).toBe(1);
      expect(page.content[0].message).toBe('Real order details');expect(page.content[0].type).toBe('MERCHANT_ORDER_NEW');
      expect(page.content[0].userId).toBe(7);
    });
    const page=http.expectOne(request=>request.url===root+'/notifications/my-notifications');
    expect(page.request.params.get('kind')).toBe('ORDER');expect(page.request.params.get('page')).toBe('1');
    page.flush({number:1,totalElements:21,totalPages:3,content:[{id:80,recipientUserId:7,content:'Real order details',templateName:'MERCHANT_ORDER_NEW',subject:'Order',channel:'IN_APP',status:'SENT',read:false,createdAt:'2026-10-15T10:00:00Z'}]});
    http.expectOne(root+'/notifications/unread-count').flush({count:18});
  }

  it('maps the actual notification DTO and preserves server pagination and unread totals', () => {
    inbox();expect(notifications.unreadCount()).toBe(18);expect(notifications.notifications().length).toBe(1);
  });

  it('persists read state before changing the inbox or unread badge', () => {
    inbox();notifications.markAsRead(80).subscribe();
    expect(notifications.notifications()[0].read).toBeFalse();
    const request=http.expectOne(root+'/notifications/80/read');expect(request.request.method).toBe('PATCH');
    request.flush({id:80,recipientUserId:7,read:true,status:'SENT',templateName:'MERCHANT_ORDER_NEW'});
    expect(notifications.notifications()[0].read).toBeTrue();expect(notifications.unreadCount()).toBe(17);
  });

  it('keeps notifications unread when saving read state fails', () => {
    inbox();notifications.markAllAsRead().subscribe({error:()=>{}});
    http.expectOne(root+'/notifications/read-all').flush({}, {status:503,statusText:'Unavailable'});
    expect(notifications.notifications()[0].read).toBeFalse();expect(notifications.unreadCount()).toBe(18);
  });

  it('uses the gateway for notification dispatch without a third-party fallback', () => {
    let failed=false;
    notifications.sendNotification({recipientEmail:'merchant@example.invalid',userId:7,subject:'Store alert',message:'Details',type:'SYSTEM',channel:'IN_APP'}).subscribe({error:()=>failed=true});
    const request=http.expectOne(root+'/notifications/send');expect(request.request.body.content).toBe('Details');
    request.flush({}, {status:503,statusText:'Unavailable'});expect(failed).toBeTrue();
    expect(toast.success).not.toHaveBeenCalled();
  });

  it('clears unread alerts and previews when the account changes',()=>{
    inbox();notifications.selectedEmailPreview.set(notifications.notifications()[0]);
    notifications.resetSession();currentUser={id:8,role:'DELIVERY_AGENT'};
    expect(notifications.notifications()).toEqual([]);expect(notifications.unreadCount()).toBe(0);expect(notifications.selectedEmailPreview()).toBeNull();
  });
  it('ignores an old account inbox response after signing in to another portal',()=>{
    notifications.getMyNotifications().subscribe();
    const page=http.expectOne(request=>request.url===root+'/notifications/my-notifications');const count=http.expectOne(root+'/notifications/unread-count');
    notifications.resetSession();currentUser={id:8,role:'DELIVERY_AGENT'};
    page.flush({content:[{id:9,recipientUserId:7,content:'Private merchant message'}],totalElements:1,totalPages:1,number:0});count.flush({count:6});
    expect(notifications.notifications()).toEqual([]);expect(notifications.unreadCount()).toBe(0);
  });
  it('keeps a late mark-all response from clearing another account unread badge',()=>{
    inbox();notifications.markAllAsRead().subscribe();const update=http.expectOne(root+'/notifications/read-all');
    notifications.resetSession();currentUser={id:8,role:'ADMIN'};
    notifications.refreshUnreadCount().subscribe();http.expectOne(root+'/notifications/unread-count').flush({count:12});
    update.flush(null);expect(notifications.unreadCount()).toBe(12);
  });
});
