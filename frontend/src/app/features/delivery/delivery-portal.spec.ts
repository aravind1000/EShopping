import { TestBed } from '@angular/core/testing';
import { provideHttpClient, HttpClient } from '@angular/common/http';
import { provideHttpClientTesting, HttpTestingController } from '@angular/common/http/testing';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { of, Subject, throwError } from 'rxjs';
import { environment } from '../../../environments/environment';
import { AuthService } from '../../core/auth/auth.service';
import { DeliveryService, AgentDeliverySummary } from '../../core/services/delivery.service';
import { PaymentService } from '../../core/services/payment.service';
import { ToastService } from '../../core/services/toast.service';
import { DeliveryDto, ReturnPickupDto } from '../../core/models/delivery.models';
import { PaymentDto } from '../../core/models/payment.models';
import { Page } from '../../core/models/api-response.models';
import { AvailableDeliveriesComponent } from './available/available-deliveries.component';
import { DeliveryDashboardComponent } from './dashboard/delivery-dashboard.component';
import { DeliveryListComponent } from './my-deliveries/delivery-list.component';
import { ReturnDeliveriesComponent } from './returns/return-deliveries.component';
const delivery={id:81,orderId:321,status:'OUT_FOR_DELIVERY',trackingNumber:'TRK-ACTUAL',deliveryAgentId:4,paymentMethod:'COD',grossAmount:410} as DeliveryDto;
const pending={id:72,orderId:321,customerId:1,amount:410,paymentMethod:'COD',status:'PENDING'} as PaymentDto;
const page=(content:DeliveryDto[]):Page<DeliveryDto>=>({content,number:0,totalPages:1,totalElements:content.length} as Page<DeliveryDto>);

describe('Delivery courier operations',()=>{
 it('releases an assigned return only once and refreshes the available assignment list',()=>{
  const returns=jasmine.createSpyObj<DeliveryService>('DeliveryService',['updateReturnPickupStatus','getReturnDeliveries']);
  const response=new Subject<ReturnPickupDto>();returns.updateReturnPickupStatus.and.returnValue(response);
  returns.getReturnDeliveries.and.returnValue(of({...page([]),content:[]}));
  const auth={isAdmin:()=>false,currentUser:()=>({id:4})} as AuthService;
  const component=new ReturnDeliveriesComponent(returns,auth,toast);component.filter='MY_ASSIGNED';
  const pickup={id:90,deliveryAgentId:4,status:'ASSIGNED'} as ReturnPickupDto;
  component.release(pickup);component.release(pickup);expect(returns.updateReturnPickupStatus).toHaveBeenCalledTimes(1);
  response.next({...pickup,status:'AVAILABLE',deliveryAgentId:undefined});response.complete();
  expect(component.busyId()).toBeNull();expect(returns.getReturnDeliveries).toHaveBeenCalledWith(0,10,'MY_ASSIGNED');
 });
 it('does not release another couriers return or an already collected parcel',()=>{
  const returns=jasmine.createSpyObj<DeliveryService>('DeliveryService',['updateReturnPickupStatus']);
  const auth={isAdmin:()=>false,currentUser:()=>({id:4})} as AuthService;
  const component=new ReturnDeliveriesComponent(returns,auth,toast);
  component.release({id:90,deliveryAgentId:7,status:'ASSIGNED'} as ReturnPickupDto);
  component.release({id:91,deliveryAgentId:4,status:'PICKED_UP'} as ReturnPickupDto);
  expect(returns.updateReturnPickupStatus).not.toHaveBeenCalled();
 });
 it('ignores an older shipment response after the route filter changes',()=>{
  const older=new Subject<Page<DeliveryDto>>();const latest=new Subject<Page<DeliveryDto>>();
  shipments.getMyDeliveries.and.returnValues(older,latest);list.statusFilter='DELIVERED';list.loadDeliveries(0);
  list.statusFilter='PICKED_UP';list.loadDeliveries(0);
  older.next(page([{...delivery,status:'DELIVERED'}]));older.complete();
  expect(list.deliveries()).toEqual([]);expect(list.loading()).toBeTrue();
  latest.next(page([{...delivery,status:'PICKED_UP'}]));latest.complete();
  expect(list.deliveries()[0].status).toBe('PICKED_UP');expect(list.loading()).toBeFalse();
 });
 it('rejects payment data belonging to another order before any cash collection',()=>{
  payments.getPaymentByOrderId.and.returnValue(of({...pending,orderId:999}));list.openCompleteModal(delivery);
  list.codConfirmed=true;list.finalizeDelivery();expect(list.canFinalize()).toBeFalse();
  expect(payments.collectCodPayment).not.toHaveBeenCalled();expect(shipments.updateDeliveryStatus).not.toHaveBeenCalled();
  expect(list.completionError()).toContain('does not match');
 });
 let shipments:jasmine.SpyObj<DeliveryService>;let payments:jasmine.SpyObj<PaymentService>;let toast:jasmine.SpyObj<ToastService>;let list:DeliveryListComponent;
 beforeEach(()=>{TestBed.configureTestingModule({});shipments=jasmine.createSpyObj('DeliveryService',['getMyDeliveries','getAvailableDeliveries','acceptDelivery','updateDeliveryStatus','getAgentSummary']);payments=jasmine.createSpyObj('PaymentService',['getPaymentByOrderId','collectCodPayment']);toast=jasmine.createSpyObj('ToastService',['success','error']);shipments.getMyDeliveries.and.returnValue(of(page([delivery])));payments.getPaymentByOrderId.and.returnValue(of(pending));const route={queryParamMap:of(convertToParamMap({}))} as ActivatedRoute;list=TestBed.runInInjectionContext(()=>new DeliveryListComponent(shipments,payments,toast,route));});
 it('keeps current server status when a transition is rejected',()=>{list.deliveries.set([delivery]);shipments.updateDeliveryStatus.and.returnValue(throwError(()=>({error:{message:'Not assigned'}})));list.updateStatus(delivery,'DELIVERED');expect(list.deliveries()[0].status).toBe('OUT_FOR_DELIVERY');expect(toast.success).not.toHaveBeenCalled();expect(toast.error).toHaveBeenCalledWith('Not assigned');expect(list.busyId()).toBeNull();});
 it('filters assigned shipments at the server using route status',()=>{const route={queryParamMap:of(convertToParamMap({status:'DELIVERED'}))} as ActivatedRoute;const component=TestBed.runInInjectionContext(()=>new DeliveryListComponent(shipments,payments,toast,route));component.ngOnInit();expect(shipments.getMyDeliveries).toHaveBeenCalledWith(0,10,'DELIVERED');});
 it('verifies the real payment and requires explicit exact cash confirmation',()=>{list.openCompleteModal(delivery);expect(payments.getPaymentByOrderId).toHaveBeenCalledWith(321);expect(list.canFinalize()).toBeFalse();list.finalizeDelivery();expect(payments.collectCodPayment).not.toHaveBeenCalled();list.codConfirmed=true;expect(list.canFinalize()).toBeTrue();});
 it('collects by payment ID before completing handover',()=>{list.openCompleteModal(delivery);list.codConfirmed=true;const collection=new Subject<PaymentDto>();payments.collectCodPayment.and.returnValue(collection);shipments.updateDeliveryStatus.and.returnValue(of({...delivery,status:'DELIVERED'}));list.finalizeDelivery();expect(payments.collectCodPayment).toHaveBeenCalledWith(72,410);expect(shipments.updateDeliveryStatus).not.toHaveBeenCalled();collection.next({...pending,status:'SUCCESS'});collection.complete();expect(shipments.updateDeliveryStatus).toHaveBeenCalledWith(81,'DELIVERED','Package handed over to recipient');expect(list.selectedDeliveryForCompletion()).toBeNull();expect(toast.success).toHaveBeenCalledWith('Delivery completed.');});
 it('keeps handover open and sends no delivery success after collection fails',()=>{list.openCompleteModal(delivery);list.codConfirmed=true;payments.collectCodPayment.and.returnValue(throwError(()=>({error:{message:'Cash collection failed'}})));list.finalizeDelivery();expect(shipments.updateDeliveryStatus).not.toHaveBeenCalled();expect(list.selectedDeliveryForCompletion()).toEqual(delivery);expect(list.completionError()).toBe('Cash collection failed');expect(toast.success).not.toHaveBeenCalled();expect(list.isFinalizing()).toBeFalse();});
 it('retries a failed delivery save without collecting recorded cash again',()=>{list.openCompleteModal(delivery);list.codConfirmed=true;payments.collectCodPayment.and.returnValue(of({...pending,status:'SUCCESS'}));shipments.updateDeliveryStatus.and.returnValue(throwError(()=>({error:{message:'Shipment unavailable'}})));list.finalizeDelivery();expect(list.completionPayment()?.status).toBe('SUCCESS');expect(list.selectedDeliveryForCompletion()).toEqual(delivery);shipments.updateDeliveryStatus.and.returnValue(of({...delivery,status:'DELIVERED'}));list.finalizeDelivery();expect(payments.collectCodPayment).toHaveBeenCalledTimes(1);expect(shipments.updateDeliveryStatus).toHaveBeenCalledTimes(2);expect(toast.success).toHaveBeenCalledTimes(1);});
 it('blocks handover when payment verification fails or is not payable',()=>{payments.getPaymentByOrderId.and.returnValue(throwError(()=>({error:{message:'Forbidden'}})));list.openCompleteModal(delivery);expect(list.canFinalize()).toBeFalse();expect(list.completionError()).toBe('Forbidden');payments.getPaymentByOrderId.and.returnValue(of({...pending,status:'REFUNDED'}));list.loadCompletionPayment(delivery);expect(list.canFinalize()).toBeFalse();});
 it('does not collect cash for a prepaid successful order',()=>{payments.getPaymentByOrderId.and.returnValue(of({...pending,paymentMethod:'WALLET',status:'SUCCESS'}));shipments.updateDeliveryStatus.and.returnValue(of({...delivery,status:'DELIVERED'}));list.openCompleteModal(delivery);list.finalizeDelivery();expect(payments.collectCodPayment).not.toHaveBeenCalled();expect(shipments.updateDeliveryStatus).toHaveBeenCalled();});
 it('ignores an older payment response after switching handover dialogs',()=>{const oldRequest=new Subject<PaymentDto>();const newRequest=new Subject<PaymentDto>();payments.getPaymentByOrderId.and.returnValues(oldRequest,newRequest);list.openCompleteModal(delivery);list.closeCompleteModal();const nextDelivery={...delivery,id:82,orderId:322};list.openCompleteModal(nextDelivery);oldRequest.next(pending);oldRequest.complete();expect(list.completionPayment()).toBeNull();expect(list.paymentLoading()).toBeTrue();newRequest.next({...pending,id:73,orderId:322});newRequest.complete();expect(list.completionPayment()?.id).toBe(73);expect(list.paymentLoading()).toBeFalse();});
 it('returns to an existing page when the final task on a page has been released',()=>{shipments.getMyDeliveries.and.returnValues(of({...page([]),number:2,totalPages:2,totalElements:20}),of({...page([delivery]),number:1,totalPages:2,totalElements:20}));list.loadDeliveries(2);expect(shipments.getMyDeliveries.calls.argsFor(0)).toEqual([2,10,undefined]);expect(shipments.getMyDeliveries.calls.argsFor(1)).toEqual([1,10,undefined]);expect(list.currentPage()).toBe(1);expect(list.deliveries()).toEqual([delivery]);expect(list.loading()).toBeFalse();});
 it('reports pickup claiming errors and prevents duplicate claim requests',()=>{const response=new Subject<DeliveryDto>();shipments.acceptDelivery.and.returnValue(response);shipments.getAvailableDeliveries.and.returnValue(of(page([])));const component=new AvailableDeliveriesComponent(shipments,toast);component.deliveries.set([{...delivery,status:'AVAILABLE'}]);component.takeDelivery(delivery);component.takeDelivery(delivery);expect(shipments.acceptDelivery).toHaveBeenCalledTimes(1);response.error({error:{message:'Claimed by another courier'}});expect(toast.success).not.toHaveBeenCalled();expect(toast.error).toHaveBeenCalledWith('Claimed by another courier');expect(component.claimingId).toBeNull();});
 it('uses the full database summary rather than a truncated first page',()=>{const summary={totalDeliveries:145,availableDeliveries:20,assignedDeliveries:9,pickedUpDeliveries:3,outForDeliveryDeliveries:3,deliveredDeliveries:130,failedDeliveries:0,cancelledDeliveries:0} as AgentDeliverySummary;shipments.getAgentSummary.and.returnValue(of(summary));const component=new DeliveryDashboardComponent({currentUser:()=>({username:'courier'})} as AuthService,shipments);component.load();expect(component.summary()?.deliveredDeliveries).toBe(130);expect(shipments.getMyDeliveries).not.toHaveBeenCalled();});
});

describe('Authoritative delivery API',()=>{let service:DeliveryService;let requests:HttpTestingController;let old:string|null;
 beforeEach(()=>{old=localStorage.getItem('esz_deliveries');localStorage.setItem('esz_deliveries',JSON.stringify([delivery]));TestBed.configureTestingModule({providers:[provideHttpClient(),provideHttpClientTesting()]});service=new DeliveryService(TestBed.inject(HttpClient));requests=TestBed.inject(HttpTestingController);});afterEach(()=>{requests.verify();old===null?localStorage.removeItem('esz_deliveries'):localStorage.setItem('esz_deliveries',old);});
 it('preserves a real empty pool without exposing cached shipments',()=>{service.getAvailableDeliveries().subscribe(result=>expect(result.content).toEqual([]));requests.expectOne(request=>request.url.endsWith('/delivery/available')).flush(page([]));});
 it('propagates assignment rejection without changing the browser cache',()=>{const before=localStorage.getItem('esz_deliveries');const rejected=jasmine.createSpy('rejected');service.assignDelivery(81,4,'real_courier').subscribe({next:()=>fail('Must reject'),error:rejected});const request=requests.expectOne(environment.apiBaseUrl+'/api/v1/delivery/81/assign');expect(request.request.method).toBe('POST');request.flush({}, {status:400,statusText:'Rejected'});expect(rejected).toHaveBeenCalled();expect(localStorage.getItem('esz_deliveries')).toBe(before);});
 it('sends remarks and preserves actual HTTP status failures',()=>{const rejected=jasmine.createSpy('rejected');service.updateDeliveryStatus(81,'DELIVERED','Actual handover').subscribe({next:()=>fail('Must reject'),error:rejected});const request=requests.expectOne(environment.apiBaseUrl+'/api/v1/delivery/81/status');expect(request.request.body).toEqual({status:'DELIVERED',remarks:'Actual handover'});request.flush({}, {status:503,statusText:'Unavailable'});expect(rejected).toHaveBeenCalled();});
 it('uses persisted return pickups and server-authorized claiming without browser seeding',()=>{const before=localStorage.getItem('esz_deliveries');service.getReturnDeliveries(1,10,'AVAILABLE').subscribe(result=>expect(result.content).toEqual([]));const list=requests.expectOne(request=>request.url.endsWith('/delivery/returns'));expect(list.request.params.get('filter')).toBe('AVAILABLE');expect(list.request.params.get('page')).toBe('1');list.flush(page([]));const rejected=jasmine.createSpy('rejected');service.claimReturnDelivery(9001).subscribe({error:rejected});const claim=requests.expectOne(environment.apiBaseUrl+'/api/v1/delivery/returns/9001/claim');expect(claim.request.method).toBe('POST');claim.flush({message:'Already claimed'}, {status:409,statusText:'Conflict'});expect(rejected).toHaveBeenCalledTimes(1);expect(localStorage.getItem('esz_deliveries')).toBe(before);});
});
