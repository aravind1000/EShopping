import { Injectable, signal } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable, forkJoin, map, tap, catchError, throwError } from 'rxjs';
import { environment } from '../../../environments/environment';
import { NotificationDto, SendNotificationRequest, NotificationStatus } from '../models/notification.models';
import { Page } from '../models/api-response.models';
import { ToastService } from './toast.service';
import { AuthService } from '../auth/auth.service';

export interface EmailJsConfig { serviceId: string; templateId: string; publicKey: string; enabled: boolean; }
interface ServerNotification extends Partial<NotificationDto> { recipientUserId?: number; content?: string; templateName?: string; }
@Injectable({ providedIn: 'root' })
export class NotificationService {
  private readonly baseUrl = environment.apiBaseUrl + '/api/v1/notifications';
  private notificationsSignal = signal<NotificationDto[]>([]);
  private unreadSignal = signal(0);
  public notifications = this.notificationsSignal.asReadonly();
  public unreadCount = this.unreadSignal.asReadonly();
  public selectedEmailPreview = signal<NotificationDto | null>(null);
  constructor(private http: HttpClient, private toast: ToastService, private authService: AuthService) {}
  getEmailJsConfig(): EmailJsConfig {
    try {return JSON.parse(localStorage.getItem('esz_emailjs_config') || 'null') || {serviceId:'',templateId:'',publicKey:'',enabled:false};}
    catch {return {serviceId:'',templateId:'',publicKey:'',enabled:false};}
  }
  saveEmailJsConfig(config: EmailJsConfig): void {localStorage.setItem('esz_emailjs_config',JSON.stringify(config));}
  resetSession(): void {this.notificationsSignal.set([]);this.unreadSignal.set(0);this.selectedEmailPreview.set(null);this.sessionVersion++;}
  private sessionVersion = 0;
  refreshUnreadCount(): Observable<number> {
    const userId=this.authService.currentUser()?.id, version=this.sessionVersion;
    return this.http.get<{count:number}>(this.baseUrl+'/unread-count').pipe(map(result=>{
      if(version===this.sessionVersion && userId===this.authService.currentUser()?.id)this.unreadSignal.set(result.count);
      return result.count;
    }));
  }
  refreshNotifications(): void {
    if (!this.authService.currentUser()) {this.notificationsSignal.set([]);this.unreadSignal.set(0);return;}
    this.getMyNotifications().subscribe({error:()=>{}});
  }
  private fromServer(notification: ServerNotification): NotificationDto {
    return {id:notification.id!, recipientEmail:notification.recipientEmail || '', userId:notification.recipientUserId ?? notification.userId,
      subject:notification.subject || '', message:notification.content ?? notification.message ?? '',
      type:notification.templateName ?? notification.type ?? 'SYSTEM', channel:notification.channel,
      status:notification.status!, read:notification.read === true, createdAt:notification.createdAt!};
  }
  getMyNotifications(page = 0, size = 10, kind = 'ALL'): Observable<Page<NotificationDto>> {
    const userId=this.authService.currentUser()?.id, version=this.sessionVersion;
    const params = new HttpParams().set('page',page).set('size',size).set('sort','createdAt,desc').set('kind',kind);
    return forkJoin({page:this.http.get<Page<ServerNotification>>(this.baseUrl + '/my-notifications',{params}),count:this.http.get<{count:number}>(this.baseUrl + '/unread-count')}).pipe(
      map(result => {const page={...result.page,content:result.page.content.map(n=>this.fromServer(n))};if(version===this.sessionVersion && userId===this.authService.currentUser()?.id){this.notificationsSignal.set(page.content);this.unreadSignal.set(result.count.count);}return page;})
    );
  }
  getAllNotifications(status?: NotificationStatus, page = 0, size = 10): Observable<Page<NotificationDto>> {
    let params=new HttpParams().set('page',page).set('size',size).set('sort','createdAt,desc');if(status)params=params.set('status',status);
    return this.http.get<Page<ServerNotification>>(this.baseUrl,{params}).pipe(map(page=>({...page,content:page.content.map(n=>this.fromServer(n))})));
  }
  sendNotification(request: SendNotificationRequest): Observable<NotificationDto> {
    return this.http.post<ServerNotification>(this.baseUrl + '/send', {recipientEmail:request.recipientEmail,recipientUserId:request.userId ?? this.authService.currentUser()?.id,
      subject:request.subject,content:request.message,templateName:request.type,channel:request.channel || 'IN_APP'}).pipe(
      map(n=>this.fromServer(n)),tap(notification=>{if(notification.userId===this.authService.currentUser()?.id)this.refreshNotifications();}),
      catchError(error=>{this.toast.error(error?.error?.message || 'Unable to save the notification.');return throwError(()=>error);})
    );
  }
  dispatchNotification(request: SendNotificationRequest, showToast = false): void {
    this.sendNotification(request).subscribe({next:notification=>{if(showToast){if(notification.status==='FAILED')this.toast.error('Notification recorded, but delivery failed.');else this.toast.success('Notification recorded.');}},error:()=>{}});
  }
  markAsRead(id: number): Observable<NotificationDto> {
    const userId=this.authService.currentUser()?.id, version=this.sessionVersion;
    return this.http.patch<ServerNotification>(this.baseUrl + '/' + id + '/read',null).pipe(map(n=>this.fromServer(n)),tap(notification=>{
      if(version!==this.sessionVersion || userId!==this.authService.currentUser()?.id)return;
      const previous=this.notificationsSignal().find(n=>n.id===id);this.notificationsSignal.update(list=>list.map(n=>n.id===id?notification:n));
      if(previous && !previous.read)this.unreadSignal.update(count=>Math.max(0,count-1));
    }));
  }
  markAllAsRead(): Observable<void> {
    const userId=this.authService.currentUser()?.id, version=this.sessionVersion;
    return this.http.patch<void>(this.baseUrl + '/read-all',null).pipe(tap(()=>{if(version!==this.sessionVersion || userId!==this.authService.currentUser()?.id)return;this.notificationsSignal.update(list=>list.map(n=>({...n,read:true})));this.unreadSignal.set(0);}));
  }
  previewEmail(notification: NotificationDto): void {
    const userId=this.authService.currentUser()?.id, version=this.sessionVersion;
    this.selectedEmailPreview.set(notification);
    this.markAsRead(notification.id).subscribe({next:updated=>{if(version===this.sessionVersion && userId===this.authService.currentUser()?.id)this.selectedEmailPreview.set(updated);},error:()=>this.toast.error('Unable to mark the notification as read.')});
  }
  closeEmailPreview(): void {this.selectedEmailPreview.set(null);}
}
