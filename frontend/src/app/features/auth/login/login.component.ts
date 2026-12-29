import { Component, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormBuilder, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router, RouterModule, ActivatedRoute } from '@angular/router';
import { AuthService } from '../../../core/auth/auth.service';
import { LogoComponent } from '../../../shared/components/logo/logo.component';
import { ToastService } from '../../../core/services/toast.service';


@Component({
  selector: 'app-login',
  standalone: true,
  imports: [CommonModule, ReactiveFormsModule, RouterModule, LogoComponent],
  template: `
    <div class="auth-page">
      <div class="auth-card card-glass animate-fade-in">
        <div class="auth-header">
          <a routerLink="/" class="auth-logo">
            <app-logo [height]="42"></app-logo>
          </a>
          <h2>Welcome Back</h2>
          <p>Sign in to your EShopping Zone account</p>
        </div>

        <form [formGroup]="loginForm" (ngSubmit)="onSubmit()" class="auth-form">
          <div class="form-group">
            <label class="form-label" for="usernameOrEmail">Username or Email</label>
            <input
              id="usernameOrEmail"
              type="text"
              autocomplete="username"
              formControlName="usernameOrEmail"
              placeholder="e.g. john_doe or john@example.com"
              class="form-control"
              [class.is-invalid]="f['usernameOrEmail'].touched && f['usernameOrEmail'].invalid"
            />
            <div *ngIf="f['usernameOrEmail'].touched && f['usernameOrEmail'].invalid" class="form-error">
              Please enter your username or email address.
            </div>
          </div>

          <div class="form-group">
            <div class="label-row">
              <label class="form-label" for="password">Password</label>
              <a routerLink="/forgot-password" class="forgot-link">Forgot Password?</a>
            </div>
            <input
              id="password"
              type="password"
              autocomplete="current-password"
              formControlName="password"
              placeholder="Enter your password"
              class="form-control"
              [class.is-invalid]="f['password'].touched && f['password'].invalid"
            />
            <div *ngIf="f['password'].touched && f['password'].invalid" class="form-error">
              Password is required.
            </div>
          </div>

          <button type="submit" class="btn btn-primary btn-lg submit-btn" [disabled]="loginForm.invalid || isLoading">
            <span *ngIf="!isLoading">Sign In</span>
            <span *ngIf="isLoading">Signing in...</span>
          </button>
        </form>

        <p class="social-unavailable">Google and GitHub sign-in are unavailable. Use your account credentials.</p>

        <div class="auth-footer">
          <p>Don't have an account? <a routerLink="/register" class="register-link">Create Account</a></p>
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
      max-width: 460px;
      width: 100%;
      padding: 2.5rem;
      background: rgba(255, 255, 255, 0.95);
      border: 1px solid var(--border-subtle);
      border-radius: var(--radius-xl);
      box-shadow: 0 20px 40px -15px rgba(0, 0, 0, 0.08);
    }
    .auth-header {
      text-align: center;
      margin-bottom: 2rem;
    }
    .auth-logo {
      display: inline-block;
      margin-bottom: 1.25rem;
    }
    .auth-header h2 {
      font-size: 1.75rem;
      font-weight: 800;
      color: var(--text-primary);
      margin-bottom: 0.35rem;
    }
    .auth-header p {
      font-size: 0.9rem;
      color: var(--text-secondary);
    }
    .label-row {
      display: flex;
      justify-content: space-between;
      align-items: center;
    }
    .forgot-link {
      font-size: 0.8125rem;
      color: var(--primary-600);
      font-weight: 600;
    }
    .forgot-link:hover { text-decoration: underline; }
    .submit-btn {
      width: 100%;
      margin-top: 0.5rem;
    }
    .social-unavailable { color: var(--text-secondary); font-size: .82rem; text-align: center; margin: 1.25rem 0; }

    .auth-footer {
      text-align: center;
      font-size: 0.9rem;
      color: var(--text-secondary);
      border-top: 1px solid var(--border-subtle);
      padding-top: 1.25rem;
    }
    .register-link {
      color: var(--primary-600);
      font-weight: 700;
    }
    .register-link:hover { text-decoration: underline; }


  `]
})
export class LoginComponent implements OnInit {
  loginForm!: FormGroup;
  isLoading: boolean = false;
  returnUrl: string = '/';

  constructor(
    private fb: FormBuilder,
    private authService: AuthService,
    private router: Router,
    private route: ActivatedRoute,
    private toast: ToastService
  ) {}

  ngOnInit(): void {
    this.returnUrl = this.route.snapshot.queryParams['returnUrl'] || '/';
    const prefillUser = this.route.snapshot.queryParams['usernameOrEmail'] || this.route.snapshot.queryParams['email'] || '';

    this.loginForm = this.fb.group({
      usernameOrEmail: [prefillUser, [Validators.required, Validators.pattern(/.*\S.*/)]],
      password: ['', [Validators.required]]
    });
  }

  get f() {
    return this.loginForm.controls;
  }

  onSubmit(): void {
    if (this.isLoading) return;
    if (this.loginForm.invalid) {
      this.loginForm.markAllAsTouched();
      return;
    }

    this.isLoading = true;
    this.authService.login({...this.loginForm.value, usernameOrEmail: this.loginForm.value.usernameOrEmail.trim()}, this.returnUrl).subscribe({
      next: () => {
        this.isLoading = false;
      },
      error: () => {
        this.isLoading = false;
      }
    });
  }

}
