import { Component, OnInit, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormBuilder, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router, RouterModule, ActivatedRoute } from '@angular/router';
import { AuthService } from '../../../core/auth/auth.service';
import { ProductService } from '../../../core/services/product.service';
import { UserRole } from '../../../core/models/auth.models';
import { CategoryDto } from '../../../core/models/product.models';
import { LogoComponent } from '../../../shared/components/logo/logo.component';
import { ToastService } from '../../../core/services/toast.service';


@Component({
  selector: 'app-register',
  standalone: true,
  imports: [CommonModule, ReactiveFormsModule, RouterModule, LogoComponent],
  template: `
    <div class="auth-page">
      <div class="auth-card card-glass animate-fade-in">
        <div class="auth-header">
          <a routerLink="/" class="auth-logo">
            <app-logo [height]="42"></app-logo>
          </a>
          <h2>Create Account</h2>
          <p>Join EShopping Zone as a Customer, Merchant, or Partner</p>
        </div>

        <!-- Role Selector Pills -->
        <div class="role-selector">
          <button
            type="button"
            class="role-pill"
            [class.active]="selectedRole === 'CUSTOMER'"
            (click)="selectRole('CUSTOMER')"
          >
            <i class="bi bi-bag-check me-1"></i> Shopper
          </button>
          <button
            type="button"
            class="role-pill"
            [class.active]="selectedRole === 'MERCHANT'"
            (click)="selectRole('MERCHANT')"
          >
            <i class="bi bi-shop me-1"></i> Merchant
          </button>
          <button
            type="button"
            class="role-pill"
            [class.active]="selectedRole === 'DELIVERY_AGENT'"
            (click)="selectRole('DELIVERY_AGENT')"
          >
            <i class="bi bi-truck me-1"></i> Courier
          </button>
        </div>

        <form [formGroup]="registerForm" (ngSubmit)="onSubmit()" class="auth-form">
          <div class="form-group">
            <label class="form-label" for="username">Username</label>
            <input
              id="username"
              type="text"
              formControlName="username"
              placeholder="e.g. alex_stone"
              class="form-control"
              [class.is-invalid]="f['username'].touched && f['username'].invalid"
            />
            <div *ngIf="f['username'].touched && f['username'].invalid" class="form-error">
              Username must be between 3 and 50 characters.
            </div>
          </div>

          <div class="form-group">
            <label class="form-label" for="email">Email Address</label>
            <input
              id="email"
              type="email"
              formControlName="email"
              placeholder="e.g. alex@example.com"
              class="form-control"
              [class.is-invalid]="f['email'].touched && f['email'].invalid"
            />
            <div *ngIf="f['email'].touched && f['email'].invalid" class="form-error">
              Please enter a valid email address.
            </div>
          </div>

          <div class="form-group">
            <label class="form-label" for="password">Password</label>
            <input
              id="password"
              type="password"
              formControlName="password"
              placeholder="At least 8 chars with upper, lower, digit, symbol"
              class="form-control"
              [class.is-invalid]="f['password'].touched && f['password'].invalid"
            />
            <div *ngIf="f['password'].touched && f['password'].invalid" class="form-error">
              Password must be 8+ characters and include uppercase, lowercase, digit, and special character.
            </div>
          </div>

          <!-- Merchant Domain Category Selection -->
          <div *ngIf="selectedRole === 'MERCHANT'" class="merchant-domain-box animate-fade-in">
            <div class="domain-box-header">
              <span class="domain-icon"><i class="bi bi-tag-fill"></i></span>
              <div>
                <strong>Single Category Specialization</strong>
                <p>Each merchant manages exactly one product category catalog.</p>
              </div>
            </div>
            <div class="form-group mt-2">
              <p *ngIf="categoriesLoading()" role="status">Loading store categories...</p>
              <p *ngIf="categoriesError()" role="alert">{{ categoriesError() }} <button type="button" class="btn btn-secondary btn-sm" (click)="loadCategories()">Retry</button></p>
              <label class="form-label" for="assignedCategoryId">Select Your Store Category *</label>
              <select
                id="assignedCategoryId"
                formControlName="assignedCategoryId"
                class="form-control domain-select"
                [class.is-invalid]="f['assignedCategoryId'].touched && f['assignedCategoryId'].invalid"
              >
                <option value="">Choose product category...</option>
                <option *ngFor="let cat of categories()" [value]="cat.id">
                  {{ cat.name }}
                </option>
              </select>
              <div *ngIf="f['assignedCategoryId'].touched && f['assignedCategoryId'].invalid" class="form-error">
                Please select your authorized store category.
              </div>
            </div>
          </div>

          <button type="submit" class="btn btn-primary btn-lg submit-btn" [disabled]="registerForm.invalid || isLoading">
            <span *ngIf="!isLoading">Register as {{ getRoleDisplayName(selectedRole) }}</span>
            <span *ngIf="isLoading">Creating account...</span>
          </button>
        </form>

        <p class="social-unavailable">Google and GitHub sign-in are unavailable. Use your account credentials.</p>

        <div class="auth-footer">
          <p>Already have an account? <a routerLink="/login" class="login-link">Sign In</a></p>
        </div>
      </div>

    </div>
  `,
  styles: [`
    .auth-page {
      min-height: calc(100vh - 180px);
      display: flex;
      align-items: center;
      justify-content: center;
      padding: 3rem 1.25rem;
      background: linear-gradient(135deg, #eef2ff 0%, #f8fafc 50%, #ffedd5 100%);
    }
    .auth-card {
      max-width: 480px;
      width: 100%;
      padding: 2.5rem;
      background: rgba(255, 255, 255, 0.95);
      border: 1px solid var(--border-subtle);
      border-radius: var(--radius-xl);
      box-shadow: 0 20px 40px -15px rgba(0, 0, 0, 0.08);
    }
    .auth-header { text-align: center; margin-bottom: 1.5rem; }
    .auth-logo { display: inline-block; margin-bottom: 1rem; }
    .auth-header h2 { font-size: 1.75rem; font-weight: 800; color: var(--text-primary); margin-bottom: 0.25rem; }
    .auth-header p { font-size: 0.875rem; color: var(--text-secondary); }

    .role-selector {
      display: grid;
      grid-template-columns: repeat(3, 1fr);
      gap: 0.5rem;
      background: var(--bg-subtle);
      padding: 0.35rem;
      border-radius: var(--radius-lg);
      margin-bottom: 1.5rem;
    }
    .role-pill {
      background: transparent;
      border: none;
      padding: 0.6rem 0.25rem;
      font-size: 0.8125rem;
      font-weight: 700;
      color: var(--text-secondary);
      border-radius: var(--radius-md);
      cursor: pointer;
      transition: all var(--transition-fast);
      text-align: center;
    }
    .role-pill.active {
      background: #ffffff;
      color: var(--primary-700);
      box-shadow: var(--shadow-sm);
    }

    .submit-btn { width: 100%; margin-top: 0.5rem; }
    .social-unavailable { color: var(--text-secondary); font-size: .82rem; text-align: center; margin: 1.25rem 0; }

    .auth-footer {
      text-align: center;
      font-size: 0.9rem;
      color: var(--text-secondary);
      border-top: 1px solid var(--border-subtle);
      padding-top: 1.25rem;
      margin-top: 0.5rem;
    }
    .login-link { color: var(--primary-600); font-weight: 700; }

    .merchant-domain-box {
      background: linear-gradient(135deg, #f0fdf4 0%, #dcfce7 100%);
      border: 1px solid #86efac;
      border-radius: var(--radius-md);
      padding: 1rem;
      margin-bottom: 1.25rem;
    }
    .domain-box-header {
      display: flex;
      align-items: center;
      gap: 0.75rem;
    }
    .domain-icon {
      font-size: 1.5rem;
    }
    .domain-box-header strong {
      display: block;
      font-size: 0.9rem;
      color: #166534;
    }
    .domain-box-header p {
      margin: 0;
      font-size: 0.78rem;
      color: #15803d;
    }
    .domain-select {
      background: #ffffff;
      border-color: #86efac;
      font-weight: 600;
    }
    .domain-select:focus {
      border-color: #22c55e;
      box-shadow: 0 0 0 3px rgba(34, 197, 94, 0.2);
    }
  `]
})
export class RegisterComponent implements OnInit {
  registerForm!: FormGroup;
  selectedRole: UserRole = 'CUSTOMER';
  isLoading: boolean = false;
  categories = signal<CategoryDto[]>([]);
  categoriesLoading = signal(false);
  categoriesError = signal('');

  constructor(
    private fb: FormBuilder,
    private authService: AuthService,
    private productService: ProductService,
    private router: Router,
    private route: ActivatedRoute,
    private toast: ToastService
  ) {}

  ngOnInit(): void {
    const prefillEmail = this.route.snapshot.queryParams['email'] || '';
    const prefillUsername = this.route.snapshot.queryParams['username'] || '';
    const passwordPattern = '^(?=.*[0-9])(?=.*[a-z])(?=.*[A-Z])(?=.*[@#$%^&+=!]).*$';

    this.registerForm = this.fb.group({
      username: [prefillUsername, [Validators.required, Validators.minLength(3), Validators.maxLength(50), Validators.pattern(/.*\S.*/)]],
      email: [prefillEmail, [Validators.required, Validators.email, Validators.maxLength(100)]],
      password: ['', [Validators.required, Validators.minLength(8), Validators.maxLength(100), Validators.pattern(passwordPattern)]],
      assignedCategoryId: ['']
    });

    this.loadCategories();
  }

  loadCategories(): void {
    if (this.categoriesLoading()) return;
    this.categoriesLoading.set(true); this.categoriesError.set('');
    this.productService.getAllCategories().subscribe({
      next: (cats) => {
        this.categoriesLoading.set(false); this.categories.set(cats || []);
        if (!cats?.length) this.categoriesError.set('No store categories are available yet. Ask an administrator to create one.');
      },
      error: () => {
        this.categoriesLoading.set(false); this.categories.set([]);
        this.categoriesError.set('Store categories could not be loaded. Retry to register a merchant.');
      }
    });
  }

  get f() {
    return this.registerForm.controls;
  }

  selectRole(role: UserRole): void {
    if (this.isLoading || !['CUSTOMER', 'MERCHANT', 'DELIVERY_AGENT'].includes(role)) return;
    this.selectedRole = role;
    const catControl = this.registerForm.get('assignedCategoryId');
    if (role === 'MERCHANT') {
      catControl?.setValidators([Validators.required]);
    } else {
      catControl?.clearValidators();
      catControl?.setValue('');
    }
    catControl?.updateValueAndValidity();
  }

  getRoleDisplayName(role: UserRole): string {
    switch (role) {
      case 'MERCHANT': return 'Merchant';
      case 'DELIVERY_AGENT': return 'Courier';
      default: return 'Customer';
    }
  }

  onSubmit(): void {
    if (this.isLoading) return;
    if (this.registerForm.value.username.trim().length < 3) { this.toast.error('Username must contain at least three characters.'); return; }
    if (this.selectedRole === 'MERCHANT' && !this.categories().some(category => category.id === Number(this.registerForm.value.assignedCategoryId))) {
      this.registerForm.get('assignedCategoryId')?.markAsTouched();
      this.toast.error('Please select the single category your merchant store will operate in.');
      return;
    }

    if (this.registerForm.invalid) {
      this.registerForm.markAllAsTouched();
      return;
    }

    this.isLoading = true;

    let catId: number | undefined = undefined;
    let catName: string | undefined = undefined;

    if (this.selectedRole === 'MERCHANT') {
      catId = +this.registerForm.value.assignedCategoryId;
      const cat = this.categories().find(c => c.id === catId);
      catName = cat ? cat.name : undefined;
    }

    const payload = {
      username: this.registerForm.value.username.trim(),
      email: this.registerForm.value.email.trim(),
      password: this.registerForm.value.password,
      role: this.selectedRole,
      assignedCategoryId: catId,
      assignedCategoryName: catName
    };

    this.authService.register(payload).subscribe({
      next: () => {
        this.isLoading = false;
        this.router.navigate(['/login'], {
          queryParams: {
            usernameOrEmail: payload.username
          }
        });
      },
      error: () => {
        this.isLoading = false;
      }
    });
  }

}
