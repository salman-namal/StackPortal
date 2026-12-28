
import { Injectable } from '@angular/core';
import { HttpClient, HttpHeaders } from '@angular/common/http';
import { BehaviorSubject, firstValueFrom, Observable, tap } from 'rxjs';
import { appConfig } from '../config/app-config';
import { AuthenticatedUser, AuthResponse, LoginResponse } from '../models/auth.models';
import { ApiResponse } from '../models/api-response.models';

export type { AuthenticatedUser, AuthResponse, LoginResponse } from '../models/auth.models';
export type { ApiResponse } from '../models/api-response.models';

declare global {
  interface Window {
    google?: {
      accounts: {
        id: {
          initialize(configuration: {
            client_id: string;
            callback: (response: { credential?: string }) => void;
          }): void;
          prompt(callback: (notification: {
            isNotDisplayed(): boolean;
            isSkippedMoment(): boolean;
            isDismissedMoment(): boolean;
          }) => void): void;
        };
      };
    };
  }
}

@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly apiUrl = appConfig.apiBaseUrl;
  private readonly accessTokenKey = 'access_token';
  private readonly refreshTokenKey = 'refresh_token';
  private readonly rolesKey = 'roles';
  private readonly userKey = 'authenticated_user';
  private readonly scopeKey = 'authentication_scope';
  private readonly tenantCodeKey = 'authentication_tenant_code';
  private readonly googleClientId = appConfig.googleClientId;

  private loggedIn$ = new BehaviorSubject<boolean>(this.hasValidToken());
  private roles$ = new BehaviorSubject<string[]>(this.getStoredRoles());

  constructor(private http: HttpClient) {}

  login(email: string, password: string): Observable<LoginResponse> {
    const requestedTenant = this.tenantCodeFromUrl();
    const platformLogin = this.isPlatformHost() && !requestedTenant;
    let headers = new HttpHeaders({ 'Content-Type': 'application/json' });
    if (!platformLogin) {
      const tenantCode = requestedTenant || this.resolveTenantCode();
      if (tenantCode) headers = headers.set('X-Tenant-Code', tenantCode);
      else {
        const tenantId = this.resolveTenantId();
        if (tenantId !== null) headers = headers.set('X-Tenant-ID', String(tenantId));
      }
    }
    return this.http
      .post<LoginResponse>(
        `${this.apiUrl}${platformLogin ? '/auth/platform/login' : '/auth/login'}`,
        { email, password },
        { headers }
      )
      .pipe(
        tap(res => {
          if (res.success && res.data?.accessToken && res.data?.refreshToken && res.data.user) {
            const tenantCode = requestedTenant || (!platformLogin ? this.resolveTenantCode() : null);
            if (tenantCode) localStorage.setItem(this.tenantCodeKey, tenantCode);
            else localStorage.removeItem(this.tenantCodeKey);
          }
          this.handleLoginSuccess(res, platformLogin ? 'PLATFORM' : 'TENANT');
        })
      );
  }

  register(
    name: string,
    username: string,
    email: string,
    password: string
  ): Observable<ApiResponse<void>> {
    return this.http.post<ApiResponse<void>>(
      `${this.apiUrl}/auth/register`,
      {
        name,
        username,
        email,
        password
      },
      {
        headers: this.buildAuthHeaders()
      }
    );
  }

  verifyEmail(token: string): Observable<ApiResponse<void>> {
    return this.http.post<ApiResponse<void>>(
      `${this.apiUrl}/auth/verify-email`,
      { token },
      {
        headers: this.buildAuthHeaders()
      }
    );
  }

  resendVerification(email: string): Observable<ApiResponse<void>> {
    return this.http.post<ApiResponse<void>>(
      `${this.apiUrl}/auth/resend-verification`,
      { email },
      {
        headers: this.buildAuthHeaders()
      }
    );
  }

  forgotPassword(email: string): Observable<ApiResponse<void>> {
    return this.http.post<ApiResponse<void>>(
      `${this.apiUrl}/auth/forgot-password`,
      { email },
      {
        headers: this.buildAuthHeaders()
      }
    );
  }

  resetPassword(
    token: string,
    newPassword: string,
    confirmPassword: string
  ): Observable<ApiResponse<void>> {
    return this.http.post<ApiResponse<void>>(
      `${this.apiUrl}/auth/reset-password`,
      {
        token,
        newPassword,
        confirmPassword
      },
      {
        headers: this.buildAuthHeaders()
      }
    );
  }

  googleLogin(idToken: string): Observable<LoginResponse> {
    return this.http
      .post<LoginResponse>(
        `${this.apiUrl}/auth/google`,
        { idToken },
        {
          headers: this.buildAuthHeaders()
        }
      )
      .pipe(
        tap(res => this.handleLoginSuccess(res))
      );
  }

  async signInWithGoogle(): Promise<LoginResponse> {
    const idToken = await this.requestGoogleIdToken();
    return firstValueFrom(this.googleLogin(idToken));
  }

  logout(): Observable<ApiResponse<void>> {
    const refreshToken = this.getRefreshToken();

    this.clearAuth();

    return this.http.post<ApiResponse<void>>(
      `${this.apiUrl}/auth/logout?refreshToken=${encodeURIComponent(
        refreshToken ?? ''
      )}`,
      {},
      {
        headers: this.buildAuthHeaders()
      }
    );
  }

  /**
   * Builds the headers required by the backend.
   *
   * The backend TenantResolutionFilter requires:
   *
   * X-Tenant-Code: stack
   *
   * for local development.
   */
  private buildAuthHeaders(includeTenant: boolean = true): HttpHeaders {
    let headers = new HttpHeaders({
      'Content-Type': 'application/json'
    });

    return includeTenant ? this.applyTenantHeaders(headers) : headers;
  }

  /** Supplies the current tenant context to protected API calls as well as auth calls. */
  tenantHeaders(): Record<string, string> {
    if (this.getAuthenticationScope() === 'PLATFORM') {
      return {};
    }
    const tenantCode = localStorage.getItem(this.tenantCodeKey) || this.resolveTenantCode();
    const tenantId = this.resolveTenantId();
    if (tenantCode) return { 'X-Tenant-Code': tenantCode };
    if (tenantId !== null) return { 'X-Tenant-ID': String(tenantId) };
    return {};
  }

  private applyTenantHeaders(headers: HttpHeaders): HttpHeaders {
    return Object.entries(this.tenantHeaders()).reduce(
      (result, [name, value]) => result.set(name, value), headers);
  }

  /**
   * Resolve the tenant code for the current frontend.
   *
   * Supported local development URLs:
   *
   * http://localhost:4200
   *     -> stack
   *
   * http://stack.localhost:4200
   *     -> stack
   *
   * The appConfig.tenantCode can override the default local tenant.
   */
  private resolveTenantCode(): string | null {
    if (typeof window === 'undefined') {
      return null;
    }

    const hostname = window.location.hostname.toLowerCase();

    // Example:
    // stack.localhost -> stack
    if (hostname.endsWith('.localhost')) {
      const tenantCode = hostname.split('.')[0];

      if (tenantCode) {
        return tenantCode;
      }
    }

    // The bare local host is the platform/SUPER_ADMIN application. Tenant
    // users sign in through a tenant host such as stack.localhost.
    if (
      hostname === 'localhost' ||
      hostname === '127.0.0.1' ||
      hostname === '0.0.0.0'
    ) {
      return null;
    }

    // For non-local environments, use configured tenant if available.
    const configuredTenant = (appConfig as { tenantCode?: string }).tenantCode;

    return configuredTenant?.trim() || null;
  }

  private tenantCodeFromUrl(): string | null {
    if (typeof window === 'undefined') return null;
    const code = new URLSearchParams(window.location.search).get('tenant')?.trim().toLowerCase();
    return code && /^[a-z0-9-]{1,50}$/.test(code) ? code : null;
  }

  /**
   * Uses the optional numeric tenant identifier when no tenant code can be
   * derived from the host or runtime configuration. This keeps the runtime
   * config contract (tenantId or tenantCode) aligned with the API.
   */
  private resolveTenantId(): number | null {
    const tenantId = appConfig.tenantId;

    return typeof tenantId === 'number' && Number.isSafeInteger(tenantId) && tenantId > 0
      ? tenantId
      : null;
  }

  getAccessToken(): string | null {
    return localStorage.getItem(this.accessTokenKey);
  }

  getRefreshToken(): string | null {
    return localStorage.getItem(this.refreshTokenKey);
  }

  getCurrentUser(): AuthenticatedUser | null {
    const rawUser = localStorage.getItem(this.userKey);

    if (!rawUser) {
      return null;
    }

    try {
      return JSON.parse(rawUser) as AuthenticatedUser;
    } catch {
      localStorage.removeItem(this.userKey);
      return null;
    }
  }

  isLoggedIn$(): Observable<boolean> {
    return this.loggedIn$.asObservable();
  }

  rolesStream$(): Observable<string[]> {
    return this.roles$.asObservable();
  }

  hasRole(role: string): boolean {
    return this.roles$.value.includes(role);
  }

  private hasValidToken(): boolean {
    return !!this.getAccessToken();
  }

  private getStoredRoles(): string[] {
    const raw = localStorage.getItem(this.rolesKey);

    if (!raw) {
      return [];
    }

    try {
      return JSON.parse(raw) as string[];
    } catch {
      return [];
    }
  }

  private handleAuthSuccess(res: AuthResponse): void {
    if (!res.success || !res.data) {
      return;
    }

    localStorage.setItem(
      this.accessTokenKey,
      res.data.accessToken
    );

    localStorage.setItem(
      this.refreshTokenKey,
      res.data.refreshToken
    );

    localStorage.setItem(
      this.rolesKey,
      JSON.stringify(res.data.roles || [])
    );

    this.loggedIn$.next(true);
    this.roles$.next(res.data.roles || []);
  }

  private handleLoginSuccess(res: LoginResponse, scope: 'PLATFORM' | 'TENANT' = 'TENANT'): void {
    if (
      !res.success ||
      !res.data?.accessToken ||
      !res.data?.refreshToken ||
      !res.data.user
    ) {
      return;
    }

    localStorage.setItem(
      this.accessTokenKey,
      res.data.accessToken
    );

    localStorage.setItem(
      this.refreshTokenKey,
      res.data.refreshToken
    );

    localStorage.setItem(
      this.userKey,
      JSON.stringify(res.data.user)
    );

    localStorage.setItem(
      this.rolesKey,
      JSON.stringify(res.data.user.roles || [])
    );
    localStorage.setItem(this.scopeKey, scope);

    this.loggedIn$.next(true);
    this.roles$.next(res.data.user.roles || []);
  }

  private async requestGoogleIdToken(): Promise<string> {
    if (!appConfig.enableGoogleSignIn || !this.googleClientId) {
      throw new Error('Google Sign-In is not configured.');
    }

    await this.loadGoogleIdentityServices();

    return new Promise<string>((resolve, reject) => {
      if (!window.google) {
        reject(new Error('Google Sign-In is unavailable.'));
        return;
      }

      window.google.accounts.id.initialize({
        client_id: this.googleClientId,
        callback: (response) => {
          if (response.credential) {
            resolve(response.credential);
            return;
          }

          reject(
            new Error('Google Sign-In did not return an ID token.')
          );
        }
      });

      window.google.accounts.id.prompt((notification) => {
        if (
          notification.isNotDisplayed() ||
          notification.isSkippedMoment() ||
          notification.isDismissedMoment()
        ) {
          reject(
            new Error(
              'Google Sign-In was cancelled or unavailable.'
            )
          );
        }
      });
    });
  }

  private loadGoogleIdentityServices(): Promise<void> {
    if (window.google) {
      return Promise.resolve();
    }

    return new Promise<void>((resolve, reject) => {
      const existingScript = document.getElementById(
        'google-identity-services'
      );

      if (existingScript) {
        existingScript.addEventListener(
          'load',
          () => resolve(),
          { once: true }
        );

        existingScript.addEventListener(
          'error',
          () =>
            reject(
              new Error(
                'Unable to load Google Sign-In.'
              )
            ),
          { once: true }
        );

        return;
      }

      const script = document.createElement('script');

      script.id = 'google-identity-services';
      script.src = appConfig.googleIdentityServicesUrl;
      script.async = true;
      script.defer = true;

      script.onload = () => resolve();

      script.onerror = () =>
        reject(
          new Error(
            'Unable to load Google Sign-In.'
          )
        );

      document.head.appendChild(script);
    });
  }

  private clearAuth(): void {
    localStorage.removeItem(this.accessTokenKey);
    localStorage.removeItem(this.refreshTokenKey);
    localStorage.removeItem(this.rolesKey);
    localStorage.removeItem(this.userKey);
    localStorage.removeItem(this.scopeKey);
    localStorage.removeItem(this.tenantCodeKey);

    this.loggedIn$.next(false);
    this.roles$.next([]);
  }

  clearLocalSession(): void { this.clearAuth(); }
  updateStoredProfile(id:number,name:string):void { const user=this.getCurrentUser();if(user?.id===id){user.name=name;localStorage.setItem(this.userKey,JSON.stringify(user));} }

  private getAuthenticationScope(): 'PLATFORM' | 'TENANT' | null {
    const scope = localStorage.getItem(this.scopeKey);
    return scope === 'PLATFORM' || scope === 'TENANT' ? scope : null;
  }

  private isPlatformHost(): boolean {
    if (typeof window === 'undefined') return false;
    const hostname = window.location.hostname.toLowerCase();
    return hostname === 'localhost' || hostname === '127.0.0.1' || hostname === '0.0.0.0'
      || hostname === 'stackportal.salmansworkplace.workers.dev';
  }
}

