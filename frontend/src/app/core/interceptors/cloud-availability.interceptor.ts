import {Injectable} from '@angular/core';
import {HttpErrorResponse,HttpEvent,HttpHandler,HttpInterceptor,HttpRequest} from '@angular/common/http';
import {Observable,catchError,throwError} from 'rxjs';
import {appConfig} from '../config/app-config';
import {ToastService} from '../services/toast.service';

/** Inform users about a potentially waking service; never replay a request. */
@Injectable()
export class CloudAvailabilityInterceptor implements HttpInterceptor {
  constructor(private toast:ToastService) {}
  intercept(request:HttpRequest<unknown>,next:HttpHandler):Observable<HttpEvent<unknown>> {
    return next.handle(request).pipe(catchError((error:HttpErrorResponse)=>{
      const apiRoot=appConfig.apiBaseUrl.replace(/\/$/,'');
      if (appConfig.environmentName==='cloud' && (request.url===apiRoot || request.url.startsWith(apiRoot+'/'))
          && [0,502,503,504].includes(error.status)) {
        this.toast.error(request.method==='GET'
          ? 'The server may be starting. Please wait and try again.'
          : 'The server may be starting or unavailable. Check whether the action completed before trying again.');
      }
      return throwError(()=>error);
    }));
  }
}
