import { FormBuilder } from '@angular/forms';
import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, provideRouter, Router, RouterStateSnapshot, UrlTree } from '@angular/router';
import { of, Subject, throwError } from 'rxjs';
import { AuthService } from '../../core/auth/auth.service';
import { guestGuard } from '../../core/guards/guest.guard';
import { roleGuard } from '../../core/guards/role.guard';
import { ToastService } from '../../core/services/toast.service';
import { LoginComponent } from './login/login.component';
import { RegisterComponent } from './register/register.component';
import { ForgotPasswordComponent } from './forgot-password/forgot-password.component';
import { ResetPasswordComponent } from './reset-password/reset-password.component';

const route = {snapshot:{queryParams:{}}} as any;
const notices = () => jasmine.createSpyObj('ToastService',['error','success','info']);

describe('Account forms use authoritative backend outcomes', () => {
  it('keeps password recovery retryable when the server fails', () => {
    const auth=jasmine.createSpyObj('AuthService',['forgotPassword']);auth.forgotPassword.and.returnValue(throwError(()=>new Error('Unavailable')));
    const component=new ForgotPasswordComponent(new FormBuilder(),auth);component.ngOnInit();component.forgotForm.patchValue({email:'shopper@example.invalid'});component.onSubmit();
    expect(component.submitted).toBeFalse();expect(component.isLoading).toBeFalse();expect(component.errorMessage).toContain('could not be requested');
  });
  it('blocks duplicate login submissions and trims account identity', () => {
    const pending=new Subject<any>(),auth=jasmine.createSpyObj('AuthService',['login']);auth.login.and.returnValue(pending);
    const component=new LoginComponent(new FormBuilder(),auth,{} as any,route,notices());component.ngOnInit();component.loginForm.patchValue({usernameOrEmail:' shopper ',password:'Example@123'});component.onSubmit();component.onSubmit();
    expect(auth.login).toHaveBeenCalledOnceWith({usernameOrEmail:'shopper',password:'Example@123'},'/');pending.error(new Error('Rejected'));expect(component.isLoading).toBeFalse();
  });
  it('does not invent store categories on registration outages', () => {
    const catalog=jasmine.createSpyObj('ProductService',['getAllCategories']);catalog.getAllCategories.and.returnValue(throwError(()=>new Error('Unavailable')));
    const auth=jasmine.createSpyObj('AuthService',['register']),component=new RegisterComponent(new FormBuilder(),auth,catalog,{} as any,route,notices());component.ngOnInit();component.selectRole('MERCHANT');
    component.registerForm.patchValue({username:'new_merchant',email:'merchant@example.invalid',password:'Example@123',assignedCategoryId:1});component.onSubmit();
    expect(component.categories()).toEqual([]);expect(component.categoriesError()).toContain('could not be loaded');expect(auth.register).not.toHaveBeenCalled();
  });
  it('submits only the chosen real merchant category and blocks repeat registration', () => {
    const catalog=jasmine.createSpyObj('ProductService',['getAllCategories']);catalog.getAllCategories.and.returnValue(of([{id:5,name:'Books'}]));
    const pending=new Subject<any>(),auth=jasmine.createSpyObj('AuthService',['register']);auth.register.and.returnValue(pending);
    const component=new RegisterComponent(new FormBuilder(),auth,catalog,{} as any,route,notices());component.ngOnInit();component.selectRole('MERCHANT');component.registerForm.patchValue({username:' merchant ',email:'merchant@example.invalid',password:'Example@123',assignedCategoryId:5});component.onSubmit();component.onSubmit();component.selectRole('CUSTOMER');
    expect(auth.register).toHaveBeenCalledOnceWith({username:'merchant',email:'merchant@example.invalid',password:'Example@123',role:'MERCHANT',assignedCategoryId:5,assignedCategoryName:'Books'});expect(component.selectedRole).toBe('MERCHANT');pending.error(new Error('Rejected'));expect(component.isLoading).toBeFalse();
  });
  it('blocks repeat reset submissions and rejects blank tokens', () => {
    const auth=jasmine.createSpyObj('AuthService',['resetPassword']);auth.resetPassword.and.returnValue(new Subject());
    const component=new ResetPasswordComponent(new FormBuilder(),auth,{} as any,route);component.ngOnInit();component.resetForm.patchValue({token:'   ',newPassword:'Example@123'});expect(component.resetForm.invalid).toBeTrue();component.resetForm.patchValue({token:' recovery-token '});component.onSubmit();component.onSubmit();expect(auth.resetPassword).toHaveBeenCalledOnceWith({token:'recovery-token',newPassword:'Example@123'});
  });
});

describe('Portal route redirects', () => {
  let auth: jasmine.SpyObj<AuthService>;
  beforeEach(() => {
    auth=jasmine.createSpyObj('AuthService',['isAuthenticated','userRole','redirectAfterLogin']);
    TestBed.configureTestingModule({providers:[provideRouter([]),{provide:AuthService,useValue:auth},{provide:ToastService,useValue:notices()}]});
  });
  it('returns a merchant home UrlTree when an authenticated merchant opens sign in', () => {
    auth.isAuthenticated.and.returnValue(true);auth.userRole.and.returnValue('MERCHANT');
    const result=TestBed.runInInjectionContext(()=>guestGuard({} as ActivatedRouteSnapshot,{} as RouterStateSnapshot));
    expect(TestBed.inject(Router).serializeUrl(result as UrlTree)).toBe('/merchant/dashboard');expect(auth.redirectAfterLogin).not.toHaveBeenCalled();
  });
  it('redirects a courier away from customer checkout before forbidden requests occur', () => {
    auth.isAuthenticated.and.returnValue(true);auth.userRole.and.returnValue('DELIVERY_AGENT');
    const result=TestBed.runInInjectionContext(()=>roleGuard({data:{roles:['CUSTOMER']}} as unknown as ActivatedRouteSnapshot,{url:'/checkout'} as RouterStateSnapshot));
    expect(TestBed.inject(Router).serializeUrl(result as UrlTree)).toBe('/delivery/dashboard');
  });
  it('preserves customer return URLs when login is required', () => {
    auth.isAuthenticated.and.returnValue(false);auth.userRole.and.returnValue(null);
    const result=TestBed.runInInjectionContext(()=>roleGuard({data:{roles:['CUSTOMER']}} as unknown as ActivatedRouteSnapshot,{url:'/checkout'} as RouterStateSnapshot));
    expect(TestBed.inject(Router).serializeUrl(result as UrlTree)).toBe('/login?returnUrl=%2Fcheckout');
  });
});
