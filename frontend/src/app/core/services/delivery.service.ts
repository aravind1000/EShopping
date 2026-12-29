import { Injectable } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import { environment } from '../../../environments/environment';
import { DeliveryDto, DeliveryAssignmentRequest, DeliveryStatus, PublicDeliveryTrackingDto, ReturnPickupDto, ReturnPickupStatus } from '../models/delivery.models';
import { Page } from '../models/api-response.models';
import { OrderDto } from '../models/order.models';

export interface AgentDeliverySummary {
  totalDeliveries: number;
  availableDeliveries: number;
  assignedDeliveries: number;
  pickedUpDeliveries: number;
  outForDeliveryDeliveries: number;
  deliveredDeliveries: number;
  failedDeliveries: number;
  cancelledDeliveries: number;
}

@Injectable({ providedIn: 'root' })
export class DeliveryService {
  private readonly baseUrl = environment.apiBaseUrl + '/api/v1/delivery';
  constructor(private http: HttpClient) {}
  private params(page: number, size: number): HttpParams {
    return new HttpParams().set('page', page).set('size', size).set('sort', 'createdAt,desc');
  }
  getDeliveryById(id: number): Observable<DeliveryDto> {
    return this.http.get<DeliveryDto>(this.baseUrl + '/' + id);
  }
  getDeliveryByOrderId(orderId: number): Observable<DeliveryDto> {
    return this.http.get<DeliveryDto>(this.baseUrl + '/order/' + orderId);
  }
  getDeliveryByTrackingNumber(trackingNumber: string): Observable<PublicDeliveryTrackingDto> {
    return this.http.get<PublicDeliveryTrackingDto>(this.baseUrl + '/tracking/' + encodeURIComponent(trackingNumber.trim()));
  }
  getMyDeliveries(page = 0, size = 10, status?: DeliveryStatus): Observable<Page<DeliveryDto>> {
    let params = this.params(page, size); if (status) params = params.set('status', status);
    return this.http.get<Page<DeliveryDto>>(this.baseUrl + '/agent/my-deliveries', {params});
  }
  getAgentSummary(): Observable<AgentDeliverySummary> {
    return this.http.get<AgentDeliverySummary>(this.baseUrl + '/agent/summary');
  }
  getAllDeliveries(status?: DeliveryStatus, page = 0, size = 10): Observable<Page<DeliveryDto>> {
    let params = this.params(page, size); if (status) params = params.set('status', status);
    return this.http.get<Page<DeliveryDto>>(this.baseUrl, {params});
  }
  getAvailableDeliveries(page = 0, size = 10): Observable<Page<DeliveryDto>> {
    return this.http.get<Page<DeliveryDto>>(this.baseUrl + '/available', {params:this.params(page,size)});
  }
  getMerchantDeliveries(page = 0, size = 20): Observable<Page<DeliveryDto>> {
    return this.http.get<Page<DeliveryDto>>(this.baseUrl + '/merchant/my-orders', {params:this.params(page,size)});
  }
  markReadyForPickup(id: number, remarks?: string): Observable<DeliveryDto> {
    return this.http.post<DeliveryDto>(this.baseUrl + '/' + id + '/ready-for-pickup', {remarks});
  }
  acceptDelivery(id: number): Observable<DeliveryDto> {
    return this.http.post<DeliveryDto>(this.baseUrl + '/' + id + '/accept', {});
  }
  assignDelivery(id: number, deliveryAgentId: number, deliveryAgentName?: string, notes?: string): Observable<DeliveryDto> {
    const request: DeliveryAssignmentRequest = {deliveryAgentId, deliveryAgentName, notes};
    return this.http.post<DeliveryDto>(this.baseUrl + '/' + id + '/assign', request);
  }
  updateDeliveryStatus(id: number, status: DeliveryStatus, remarks?: string): Observable<DeliveryDto> {
    return this.http.patch<DeliveryDto>(this.baseUrl + '/' + id + '/status', {status, remarks});
  }
  getReturnDeliveries(page = 0, size = 10, filter: 'ALL' | 'AVAILABLE' | 'MY_ASSIGNED' = 'ALL'): Observable<Page<ReturnPickupDto>> {
    return this.http.get<Page<ReturnPickupDto>>(`${this.baseUrl}/returns`, { params: new HttpParams().set('page', page).set('size', size).set('filter', filter) });
  }
  claimReturnDelivery(id: number): Observable<ReturnPickupDto> {
    return this.http.post<ReturnPickupDto>(`${this.baseUrl}/returns/${id}/claim`, {});
  }
  updateReturnPickupStatus(id: number, status: ReturnPickupStatus, remarks?: string, receivedBy?: string): Observable<ReturnPickupDto> {
    return this.http.patch<ReturnPickupDto>(`${this.baseUrl}/returns/${id}/status`, { status, remarks, receivedBy });
  }
  startReturnToMerchant(id: number, notes?: string): Observable<ReturnPickupDto> {
    return this.updateReturnPickupStatus(id, 'IN_TRANSIT', notes);
  }
  completeMerchantHandover(id: number, receiver: string, notes?: string): Observable<ReturnPickupDto> {
    return this.updateReturnPickupStatus(id, 'RETURNED_TO_MERCHANT', notes, receiver);
  }
  createDeliveryForOrder(order: OrderDto, address?: string, name?: string, phone?: string): DeliveryDto { throw new Error('Shipments are created by the order service. Reload the order to view its shipment.'); }
}
