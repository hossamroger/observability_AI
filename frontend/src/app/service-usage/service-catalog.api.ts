import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, timeout } from 'rxjs';
import { ServiceAlias } from './service-catalog';

export interface CatalogSnapshot {
  revision:number;
  updatedAtUtc:string|null;
  writable:boolean;
  aliases:ServiceAlias[];
}

@Injectable({providedIn:'root'})
export class ServiceCatalogApi {
  private readonly path='/api/v1/service-catalog';
  constructor(private readonly http:HttpClient){}
  read():Observable<CatalogSnapshot>{
    return this.http.get<CatalogSnapshot>(this.path).pipe(timeout(15000));
  }
  replace(expectedRevision:number,aliases:ServiceAlias[]):Observable<CatalogSnapshot>{
    return this.http.put<CatalogSnapshot>(this.path,{expectedRevision,aliases}).pipe(timeout(20000));
  }
}
