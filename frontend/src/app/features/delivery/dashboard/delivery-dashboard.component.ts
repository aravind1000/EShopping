import { Component, OnInit, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { RouterModule } from '@angular/router';
import { finalize } from 'rxjs';
import { DeliveryService, AgentDeliverySummary } from '../../../core/services/delivery.service';
import { AuthService } from '../../../core/auth/auth.service';
@Component({selector:'app-delivery-dashboard',standalone:true,imports:[CommonModule,RouterModule],styleUrl:'../delivery-portal.css',template: `
<div class="delivery-page"><div class="page-head"><div><h2>Welcome, {{authService.currentUser()?.username}}</h2><p>Claim prepared shipments and keep your delivery progress up to date.</p></div><button class="btn btn-secondary" (click)="load()" [disabled]="loading()">Refresh</button></div>
<div class="notice" *ngIf="loading()" role="status">Loading delivery overview...</div><div class="error-state" *ngIf="error()" role="alert">{{error()}} <button class="btn btn-secondary btn-sm" (click)="load()">Retry</button></div>
<div class="stats-grid" *ngIf="summary() as stats"><a class="card" routerLink="/delivery/available">Available to claim<strong class="stat-value">{{stats.availableDeliveries}}</strong><span class="muted">Prepared by merchants</span></a><a class="card" routerLink="/delivery/my-deliveries">Assigned to you<strong class="stat-value">{{stats.assignedDeliveries}}</strong><span class="muted">Awaiting pickup</span></a><a class="card" routerLink="/delivery/my-deliveries" [queryParams]="{status:'PICKED_UP'}">Picked up<strong class="stat-value">{{stats.pickedUpDeliveries}}</strong></a><a class="card" routerLink="/delivery/my-deliveries" [queryParams]="{status:'OUT_FOR_DELIVERY'}">Out for delivery<strong class="stat-value">{{stats.outForDeliveryDeliveries}}</strong></a><a class="card" routerLink="/delivery/my-deliveries" [queryParams]="{status:'DELIVERED'}">Delivered<strong class="stat-value">{{stats.deliveredDeliveries}}</strong></a><div class="card">Total assigned history<strong class="stat-value">{{stats.totalDeliveries}}</strong><span class="muted">Includes {{stats.cancelledDeliveries}} cancelled and {{stats.failedDeliveries}} failed</span></div></div>
<div class="actions"><a class="btn btn-primary" routerLink="/delivery/available">Browse available pickups</a><a class="btn btn-secondary" routerLink="/delivery/returns">Return pickups</a><a class="btn btn-secondary" routerLink="/delivery/notifications">View notifications</a><a class="btn btn-secondary" routerLink="/delivery/profile">Edit profile</a></div></div>`})
export class DeliveryDashboardComponent implements OnInit {
 summary=signal<AgentDeliverySummary|null>(null); loading=signal(false); error=signal('');
 constructor(public authService:AuthService, private deliveryService:DeliveryService){}
 ngOnInit():void {this.load();}
 load():void {if(this.loading())return;this.loading.set(true);this.error.set('');this.deliveryService.getAgentSummary().pipe(finalize(()=>this.loading.set(false))).subscribe({next:summary=>this.summary.set(summary),error:err=>this.error.set(err?.error?.message||'Unable to load your delivery overview.')});}
}
