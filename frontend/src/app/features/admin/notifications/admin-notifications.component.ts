import { Component, OnInit, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormBuilder, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { NotificationsComponent } from '../../customer/notifications/notifications.component';
import { AuthService } from '../../../core/auth/auth.service';
import { UserDto } from '../../../core/models/auth.models';
import { NotificationService } from '../../../core/services/notification.service';
import { ToastService } from '../../../core/services/toast.service';
import { NotificationDto } from '../../../core/models/notification.models';
import { StatusBadgeComponent } from '../../../shared/components/status-badge/status-badge.component';
import { PaginationComponent } from '../../../shared/components/pagination/pagination.component';

@Component({
  selector: 'app-admin-notifications',
  standalone: true,
  imports: [CommonModule, ReactiveFormsModule, NotificationsComponent, StatusBadgeComponent, PaginationComponent],
  template: `
    <div class="admin-notifs-page">
      <app-notifications></app-notifications>
      <div class="page-top">
        <div>
          <h2>System Broadcast & Alerts</h2>
          <p>Send portal notifications to registered accounts and review recorded alerts</p>
        </div>
      </div>

      <p *ngIf="loadError()" role="alert">{{ loadError() }} <button (click)="loadNotifications(currentPage())">Retry</button></p>
      <p *ngIf="isLoading()">Loading notification logs...</p>
      <div class="notifs-layout">
        <!-- Send Notification Form -->
        <div class="card form-card">
          <div class="card-header">
            <h3>Dispatch Targeted Notification</h3>
          </div>
          <div class="card-body">
            <form [formGroup]="sendForm" (ngSubmit)="onSend()">
              <div class="form-group">
                <label class="form-label" for="recipientEmail">Recipient Account *</label>
                <select id="recipientEmail" formControlName="recipientUserId" class="form-select"><option [ngValue]="null">Select a registered account</option><option *ngFor="let user of users()" [ngValue]="user.id">{{ user.username }} - {{ user.role }} ({{ user.email }})</option></select>
                <p *ngIf="usersError()" role="alert">{{ usersError() }} <button type="button" (click)="loadUsers()">Retry</button></p>
              </div>

              <div class="form-group">
                <label class="form-label" for="subject">Subject *</label>
                <input
                  id="subject"
                  type="text"
                  formControlName="subject"
                  placeholder="e.g. Account Security Update"
                  class="form-control"
                />
              </div>

              <div class="form-group">
                <label class="form-label" for="notifType">Type</label>
                <select id="notifType" formControlName="type" class="form-select">
                  <option value="SYSTEM_ALERT">System Alert</option>
                  <option value="MARKETING">Marketing Promotion</option>
                  <option value="ORDER_UPDATE">Order Notification</option>
                </select>
              </div>

              <div class="form-group">
                <label class="form-label" for="message">Message Content *</label>
                <textarea
                  id="message"
                  rows="4"
                  formControlName="message"
                  placeholder="Write message details..."
                  class="form-control"
                ></textarea>
              </div>

              <button type="submit" class="btn btn-primary" [disabled]="sendForm.invalid || isSending">
                {{ isSending ? 'Sending...' : 'Dispatch Alert' }}
              </button>
            </form>
          </div>
        </div>

        <!-- System Notification Logs Table -->
        <div class="card list-card">
          <div class="card-header">
            <h3>Event Alert Logs</h3>
          </div>
          <div class="table-responsive">
            <table class="table" *ngIf="notifications().length > 0; else noLogs">
              <thead>
                <tr>
                  <th>Recipient</th>
                  <th>Subject</th>
                  <th>Type</th>
                  <th>Status</th>
                  <th>Timestamp</th>
                </tr>
              </thead>
              <tbody>
                <tr *ngFor="let n of notifications()">
                  <td>{{ n.recipientEmail || ('Account #' + n.userId) }}</td>
                  <td><strong>{{ n.subject }}</strong></td>
                  <td><code>{{ n.type }}</code></td>
                  <td>
                    <app-status-badge [status]="n.status"></app-status-badge>
                  </td>
                  <td>{{ n.createdAt | date:'medium' }}</td>
                </tr>
              </tbody>
            </table>

            <ng-template #noLogs>
              <p style="text-align: center; padding: 3rem; color: var(--text-muted);">No notification logs found.</p>
            </ng-template>
          </div>

          <div style="padding: 1rem; display: flex; justify-content: center;">
            <app-pagination
              [currentPage]="currentPage()"
              [totalPages]="totalPages()"
              (pageChange)="loadNotifications($event)"
            ></app-pagination>
          </div>
        </div>
      </div>
    </div>
  `,
  styles: [`
    .admin-notifs-page { display: flex; flex-direction: column; gap: 1.5rem; }
    .page-top h2 { font-size: 1.85rem; font-weight: 800; }
    .notifs-layout { display: grid; grid-template-columns: 360px 1fr; gap: 2rem; align-items: flex-start; }
    .form-card, .list-card { background: #ffffff; }

    @media (max-width: 900px) {
      .notifs-layout { grid-template-columns: 1fr; }
    }
  `]
})
export class AdminNotificationsComponent implements OnInit {
  notifications = signal<NotificationDto[]>([]);
  users = signal<UserDto[]>([]);
  usersError = signal('');
  loadError = signal('');
  isLoading = signal(false);
  sendForm!: FormGroup;
  isSending: boolean = false;
  currentPage = signal<number>(0);
  totalPages = signal<number>(1);

  constructor(
    private notificationService: NotificationService,
    private toast: ToastService,
    private fb: FormBuilder,
    private authService: AuthService
  ) {}

  ngOnInit(): void {
    this.sendForm = this.fb.group({
      recipientUserId: [null, Validators.required],
      subject: ['', [Validators.required, Validators.maxLength(255), Validators.pattern(/.*\S.*/)]],
      message: ['', [Validators.required, Validators.maxLength(10000), Validators.pattern(/.*\S.*/)]],
      type: ['SYSTEM_ALERT']
    });

    this.loadUsers();
    this.loadNotifications(0);
  }

  loadNotifications(page: number): void {
    this.isLoading.set(true); this.loadError.set('');
    this.notificationService.getAllNotifications(undefined, page, 10).subscribe({
      next: (res) => {
        this.isLoading.set(false);
        this.notifications.set(res.content);
        this.currentPage.set(res.number);
        this.totalPages.set(res.totalPages);
      },
      error: () => { this.isLoading.set(false); this.loadError.set('Notification logs could not be loaded.'); }
    });
  }

  onSend(): void {
    if (this.sendForm.invalid || this.isSending) return;
    const recipient = this.users().find(user => user.id === Number(this.sendForm.value.recipientUserId));
    if (!recipient) { this.toast.error('Select a registered recipient account.'); return; }

    this.isSending = true;
    this.notificationService.sendNotification({userId: recipient.id, recipientEmail: recipient.email, subject: this.sendForm.value.subject.trim(), message: this.sendForm.value.message.trim(), type: this.sendForm.value.type, channel: 'IN_APP'}).subscribe({
      next: (created) => {
        this.isSending = false;
        if (created.status === 'FAILED') this.toast.error('Notification delivery failed.');
        else this.toast.success('Portal notification saved.');
        this.loadNotifications(0);
        this.sendForm.reset({ type: 'SYSTEM_ALERT' });
      },
      error: () => {
        this.isSending = false;
        this.toast.error('The notification could not be sent. Please retry.');
      }
    });
  }
  loadUsers(): void { this.usersError.set(''); this.authService.getUsers().subscribe({ next: users => this.users.set(users), error: () => this.usersError.set('Recipient accounts could not be loaded.') }); }
}
