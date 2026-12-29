import { FormBuilder } from '@angular/forms';
import { of, Subject, throwError } from 'rxjs';
import { AdminCategoriesComponent } from './categories/admin-categories.component';
import { AdminProductsComponent } from './products/admin-products.component';
import { AdminOrdersComponent } from './orders/admin-orders.component';
import { AdminDashboardComponent } from './dashboard/admin-dashboard.component';
import { AdminDeliveryAssignmentComponent } from './delivery-assignment/admin-delivery-assignment.component';
import { AdminNotificationsComponent } from './notifications/admin-notifications.component';
import { AdminUsersComponent } from './users/admin-users.component';
import { ProductDto } from '../../core/models/product.models';
import { OrderDto } from '../../core/models/order.models';
import { DeliveryDto } from '../../core/models/delivery.models';
import { UserDto } from '../../core/models/auth.models';

const page = (content: any[], number=0, totalPages=1) => ({content,number,totalPages,last:number>=totalPages-1,totalElements:content.length});
const toast = () => jasmine.createSpyObj('ToastService',['success','error','info']);
const product = {id:1,name:'Inactive listing',active:false,price:200} as ProductDto;
const order = (id:number, number:string) => ({id,orderNumber:number,status:'CONFIRMED',customerUsername:'Customer',customerEmail:'customer@example.invalid',totalAmount:260,items:[{productName:'Actual product',unitPrice:200,quantity:1,totalPrice:200}]} as OrderDto);
const user = {id:7,username:'Partner',email:'partner@example.invalid',role:'MERCHANT',enabled:false,accountStatus:'PENDING_APPROVAL'} as UserDto;

describe('Admin portal authoritative workflows', () => {
  it('updates category search immediately and rejects whitespace names', () => {
    const service=jasmine.createSpyObj('ProductService',['getAllCategories']); service.getAllCategories.and.returnValue(of([{id:1,name:'Electronics'},{id:2,name:'Books'}]));
    const component=new AdminCategoriesComponent(service,toast(),new FormBuilder());component.ngOnInit();
    expect(component.filteredCategories().length).toBe(2);component.searchQuery.set('books');expect(component.filteredCategories().map(c=>c.id)).toEqual([2]);
    component.createForm.patchValue({name:'   '});expect(component.createForm.invalid).toBeTrue();
  });
  it('exposes retryable category load failures', () => {
    const service=jasmine.createSpyObj('ProductService',['getAllCategories']);service.getAllCategories.and.returnValue(throwError(()=>new Error('Unavailable')));
    const component=new AdminCategoriesComponent(service,toast(),new FormBuilder());component.ngOnInit();expect(component.isLoading()).toBeFalse();expect(component.loadError()).toContain('could not be loaded');
  });
  it('loads inactive products from the admin catalog and keeps rejected status unchanged', () => {
    const service=jasmine.createSpyObj('ProductService',['getAdminProducts','updateProductStatus']);service.getAdminProducts.and.returnValue(of(page([product])));service.updateProductStatus.and.returnValue(throwError(()=>new Error('Rejected')));
    const notices=toast(),component=new AdminProductsComponent(service,notices,{} as any);component.ngOnInit();expect(service.getAdminProducts).toHaveBeenCalledWith(0,15,'');
    component.toggleActive(product);expect(component.products()[0].active).toBeFalse();expect(component.busyIds().size).toBe(0);expect(notices.success).not.toHaveBeenCalled();expect(notices.error).toHaveBeenCalled();
  });
  it('blocks duplicate product status mutations while a request is pending', () => {
    const pending=new Subject<ProductDto>(),service=jasmine.createSpyObj('ProductService',['updateProductStatus']);service.updateProductStatus.and.returnValue(pending);
    const component=new AdminProductsComponent(service,toast(),{} as any);component.toggleActive(product);component.toggleActive(product);expect(service.updateProductStatus).toHaveBeenCalledTimes(1);pending.next({...product,active:true});pending.complete();expect(component.busyIds().has(1)).toBeFalse();
  });
  it('searches orders across every server page and paginates the matching set', () => {
    const service=jasmine.createSpyObj('OrderService',['getAllOrders']);service.getAllOrders.and.callFake((_status:any,number:number)=>of(page([order(number+1,number===1?'MATCH-SECOND':'FIRST')],number,2)));
    const component=new AdminOrdersComponent(service,toast());component.searchQuery='MATCH-SECOND';component.loadOrders(0);
    expect(service.getAllOrders).toHaveBeenCalledTimes(2);expect(component.orders().map(o=>o.id)).toEqual([2]);expect(component.totalElements()).toBe(1);expect(component.rawOrders().length).toBe(2);expect(component.getDeliveryFee(order(1,'FIRST'))).toBe(60);
  });
  it('does not show rejected partners as pending applications', () => {
    const auth=jasmine.createSpyObj('AuthService',['getUsers']);auth.getUsers.and.returnValue(of([user,{...user,id:8,accountStatus:'DEACTIVATED'}]));
    const component=new AdminDashboardComponent({} as any,{} as any,{} as any,{} as any,{} as any,auth,toast());component.loadPendingPartners();expect(component.pendingPartners().map(u=>u.id)).toEqual([7]);
  });
  it('allows assignment only after merchant preparation and preserves the server response', () => {
    const deliveries=jasmine.createSpyObj('DeliveryService',['assignDelivery']);deliveries.assignDelivery.and.returnValue(of({id:3,status:'ASSIGNED',deliveryAgentId:9,notes:'saved'}));
    const component=new AdminDeliveryAssignmentComponent(deliveries,{} as any,{} as any,toast());const delivery={id:3,orderId:1,status:'CREATED'} as DeliveryDto;
    component.openAssignModal(delivery);expect(component.selectedDelivery).toBeNull();
    const ready={...delivery,status:'AVAILABLE'} as DeliveryDto;component.availableAgents.set([{...user,id:9,username:'Courier',role:'DELIVERY_AGENT',enabled:true,accountStatus:'ACTIVE'}]);component.deliveries.set([ready]);component.openAssignModal(ready);component.assignAgent();
    expect(component.deliveries()[0].notes).toBe('saved');expect(component.selectedDelivery).toBeNull();
  });
  it('shows delivery request failures', () => {
    const deliveries=jasmine.createSpyObj('DeliveryService',['getAllDeliveries']);deliveries.getAllDeliveries.and.returnValue(throwError(()=>new Error('Offline')));
    const component=new AdminDeliveryAssignmentComponent(deliveries,{} as any,{} as any,toast());component.loadDeliveries(0);expect(component.isLoading()).toBeFalse();expect(component.loadError()).toContain('could not be loaded');
  });
  it('targets admin notifications to the selected real account via in-app delivery', () => {
    const notifications=jasmine.createSpyObj('NotificationService',['getAllNotifications','sendNotification']);notifications.getAllNotifications.and.returnValue(of(page([])));notifications.sendNotification.and.returnValue(of({id:10,status:'SENT'}));
    const auth=jasmine.createSpyObj('AuthService',['getUsers']);auth.getUsers.and.returnValue(of([user]));const component=new AdminNotificationsComponent(notifications,toast(),new FormBuilder(),auth);component.ngOnInit();component.sendForm.patchValue({recipientUserId:7,subject:' Account update ',message:' Message content '});component.onSend();
    expect(notifications.sendNotification).toHaveBeenCalledWith({userId:7,recipientEmail:user.email,subject:'Account update',message:'Message content',type:'SYSTEM_ALERT',channel:'IN_APP'});
  });
  it('rejects stale recipient ids instead of falling back to the current admin', () => {
    const notifications=jasmine.createSpyObj('NotificationService',['getAllNotifications','sendNotification']);notifications.getAllNotifications.and.returnValue(of(page([])));const auth=jasmine.createSpyObj('AuthService',['getUsers']);auth.getUsers.and.returnValue(of([user]));
    const notices=toast(),component=new AdminNotificationsComponent(notifications,notices,new FormBuilder(),auth);component.ngOnInit();component.sendForm.patchValue({recipientUserId:999,subject:'Alert',message:'Body'});component.onSend();expect(notifications.sendNotification).not.toHaveBeenCalled();expect(notices.error).toHaveBeenCalled();
  });
  it('does not invent seed categories and blocks merchant creation without a real category', () => {
    const products=jasmine.createSpyObj('ProductService',['getAllCategories']);products.getAllCategories.and.returnValue(throwError(()=>new Error('Offline')));const auth=jasmine.createSpyObj('AuthService',['adminCreateUser']);
    const component=new AdminUsersComponent(auth,products,toast(),{} as any,new FormBuilder());component.loadCategories();expect(component.categories()).toEqual([]);
    component.createUserForm.patchValue({username:'merchant_new',email:'merchant@example.invalid',password:'Example@123',role:'MERCHANT',assignedCategoryId:1});component.submitCreateUser();expect(auth.adminCreateUser).not.toHaveBeenCalled();
  });
  it('saves role, category and state together and keeps failed account edits open', () => {
    const auth=jasmine.createSpyObj('AuthService',['updateUserAccount','updateUserRole','updateUserCategory','updateUserStatus','currentUser']);auth.currentUser.and.returnValue({id:99});auth.updateUserAccount.and.returnValue(throwError(()=>new Error('Rejected')));
    const component=new AdminUsersComponent(auth,{} as any,toast(),{} as any,new FormBuilder());component.categories.set([{id:2,name:'Books'}]);component.openEditModal({...user,role:'CUSTOMER'});component.editUserForm.patchValue({role:'MERCHANT',assignedCategoryId:2,accountStatus:'ACTIVE',enabled:true});component.submitEditUser();
    expect(auth.updateUserAccount).toHaveBeenCalledWith(7,{role:'MERCHANT',assignedCategoryId:2,assignedCategoryName:'Books',accountStatus:'ACTIVE',enabled:true});expect(auth.updateUserRole).not.toHaveBeenCalled();expect(component.showEditModal()).toBeTrue();expect(component.isSubmitting()).toBeFalse();
  });
  it('keeps the account enabled flag consistent with its chosen status', () => {
    const component=new AdminUsersComponent({} as any,{} as any,toast(),{} as any,new FormBuilder());component.editUserForm.patchValue({accountStatus:'SUSPENDED',enabled:true});component.syncEnabledWithStatus();expect(component.editUserForm.value.enabled).toBeFalse();component.editUserForm.patchValue({enabled:true});component.syncStatusWithEnabled();expect(component.editUserForm.value.accountStatus).toBe('ACTIVE');
  });
  it('rejects category edits with whitespace-only names', () => {
    const service=jasmine.createSpyObj('ProductService',['getAllCategories']);service.getAllCategories.and.returnValue(of([]));const component=new AdminCategoriesComponent(service,toast(),new FormBuilder());component.ngOnInit();component.openEditModal({id:2,name:'Books'});component.editForm.patchValue({name:'   '});expect(component.editForm.invalid).toBeTrue();
  });
});
