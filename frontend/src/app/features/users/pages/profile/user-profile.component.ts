import {CommonModule} from '@angular/common';
import {Component,OnDestroy,OnInit} from '@angular/core';
import {FormBuilder,FormGroup,ReactiveFormsModule,Validators} from '@angular/forms';
import {Router} from '@angular/router';
import {UsersService} from '../../services/users.service';
import {UserDto} from '../../models/user.models';
import {AuthService} from '../../../../core/services/auth.service';
import {ToastService} from '../../../../core/services/toast.service';

@Component({standalone:true,imports:[CommonModule,ReactiveFormsModule],templateUrl:'./user-profile.component.html',styleUrl:'./user-profile.component.scss'})
export class UserProfileComponent implements OnInit,OnDestroy {
 user?:UserDto;loading=false;uploading=false;changing=false;error='';photoUrl?:string;
 profile=this.fb.group({name:['',[Validators.required,Validators.minLength(2),Validators.maxLength(150)]],firstName:['',[Validators.maxLength(75)]],lastName:['',[Validators.maxLength(75)]],phone:['',[Validators.maxLength(30),Validators.pattern(/^[+0-9() -]*$/)]],address:['',[Validators.maxLength(500)]]});
 password=this.fb.group({currentPassword:['',Validators.required],newPassword:['',[Validators.required,Validators.minLength(8),Validators.maxLength(72),Validators.pattern(/^(?=.*[a-z])(?=.*[A-Z])(?=.*[0-9]).+$/)]],confirmPassword:['',Validators.required]});
 constructor(private fb:FormBuilder,private users:UsersService,private toast:ToastService,private auth:AuthService,private router:Router){}
 ngOnInit(){this.loading=true;this.users.myProfile().subscribe({next:r=>{this.user=r.data;this.profile.patchValue({name:r.data.name,firstName:r.data.firstName||'',lastName:r.data.lastName||'',phone:r.data.phone||'',address:r.data.address||''});this.loading=false;if(r.data.hasProfilePicture)this.loadPicture();},error:e=>{this.error=e.error?.message||'Unable to load profile.';this.loading=false;}});}
 ngOnDestroy(){if(this.photoUrl)URL.revokeObjectURL(this.photoUrl);}
 loadPicture(){this.users.picture().subscribe({next:b=>{if(this.photoUrl)URL.revokeObjectURL(this.photoUrl);this.photoUrl=URL.createObjectURL(b);},error:()=>this.toast.error('Unable to load profile picture.')});}
 upload(event:Event){const input=event.target as HTMLInputElement;const file=input.files?.[0];if(!file||this.uploading)return;if(!['image/png','image/jpeg'].includes(file.type)||file.size>2*1024*1024){this.error='Use a PNG or JPEG image no larger than 2 MB.';input.value='';return;}this.uploading=true;this.error='';this.users.uploadPicture(file).subscribe({next:r=>{this.user=r.data;this.loadPicture();this.uploading=false;input.value='';this.toast.success('Profile picture updated.');},error:e=>{this.error=e.error?.message||'Unable to upload picture.';this.uploading=false;input.value='';}});}
 applyError(e:any,form:FormGroup,fallback:string){this.error=e.error?.message||fallback;const fields=e.error?.data;if(fields&&typeof fields==='object')Object.entries(fields).forEach(([name,message])=>{const control=form.get(name);if(control){control.setErrors({...control.errors,server:String(message)});control.markAsTouched();}});}
 fieldError(form:FormGroup,name:string){const c=form.get(name);if(!c?.touched||!c.errors)return '';return c.errors['server']||'Please check this field.';}
 save(){if(this.loading)return;if(this.profile.invalid){this.profile.markAllAsTouched();return;}const v=this.profile.getRawValue();this.loading=true;this.error='';this.users.updateProfile({name:v.name!,firstName:v.firstName||'',lastName:v.lastName||'',phone:v.phone||'',address:v.address||''}).subscribe({next:r=>{this.user=r.data;this.auth.updateStoredProfile(r.data.id,r.data.name);this.loading=false;this.toast.success('Profile updated.');},error:e=>{this.applyError(e,this.profile,'Unable to update profile.');this.loading=false;}});}
 changePassword(){if(this.changing)return;this.password.markAllAsTouched();if(this.password.invalid||this.password.value.newPassword!==this.password.value.confirmPassword){this.error='Check the password requirements and confirmation.';return;}this.changing=true;this.error='';const v=this.password.getRawValue();this.users.changePassword(v.currentPassword!,v.newPassword!).subscribe({next:()=>{this.auth.clearLocalSession();this.toast.success('Password changed. Please sign in again.');this.router.navigate(['/auth/login']);},error:e=>{this.applyError(e,this.password,'Unable to change password.');this.changing=false;}});}
}
