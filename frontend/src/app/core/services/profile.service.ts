import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, catchError, tap, throwError } from 'rxjs';
import { environment } from '../../../environments/environment';
import { UserProfileDto, AddressDto, UpdateProfileRequest } from '../models/profile.models';
import { ToastService } from './toast.service';

@Injectable({ providedIn: 'root' })
export class ProfileService {
  private readonly baseUrl = environment.apiBaseUrl + '/api/v1/profiles';
  constructor(private http: HttpClient, private toast: ToastService) {}
  getProfile(): Observable<UserProfileDto> { return this.getMyProfile(); }
  getMyProfile(): Observable<UserProfileDto> { return this.http.get<UserProfileDto>(this.baseUrl + '/me'); }
  updateProfile(request: UpdateProfileRequest): Observable<UserProfileDto> {
    const payload = { ...request, fullName: request.fullName?.trim(), phoneNumber: request.phoneNumber?.trim() || '', dateOfBirth: request.dateOfBirth || null, gender: request.gender || '' };
    return this.http.put<UserProfileDto>(this.baseUrl + '/me', payload).pipe(
      tap(() => this.toast.success('Profile updated.')),
      catchError(error => this.failure(error, 'Unable to save your profile. Please try again.')));
  }
  getAddresses(): Observable<AddressDto[]> { return this.http.get<AddressDto[]>(this.baseUrl + '/addresses'); }
  addAddress(request: AddressDto): Observable<AddressDto> {
    return this.http.post<AddressDto>(this.baseUrl + '/addresses', request).pipe(
      tap(() => this.toast.success('Address added.')),
      catchError(error => this.failure(error, 'Unable to add the address. Please try again.')));
  }
  updateAddress(id: number, request: AddressDto): Observable<AddressDto> {
    return this.http.put<AddressDto>(this.baseUrl + '/addresses/' + id, request).pipe(
      tap(() => this.toast.success('Address updated.')),
      catchError(error => this.failure(error, 'Unable to update the address. Please try again.')));
  }
  deleteAddress(id: number): Observable<void> {
    return this.http.delete<void>(this.baseUrl + '/addresses/' + id).pipe(
      tap(() => this.toast.info('Address removed.')),
      catchError(error => this.failure(error, 'Unable to remove the address. Please try again.')));
  }
  setDefaultAddress(id: number): Observable<AddressDto> {
    return this.http.patch<AddressDto>(this.baseUrl + '/addresses/' + id + '/default', null).pipe(
      tap(() => this.toast.success('Default address updated.')),
      catchError(error => this.failure(error, 'Unable to set the default address. Please try again.')));
  }
  private failure(error: any, fallback: string): Observable<never> {
    this.toast.error(error?.error?.message || fallback); return throwError(() => error);
  }
}
