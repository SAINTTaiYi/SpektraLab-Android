// SPDX-License-Identifier: GPL-3.0-or-later
#include <stdio.h>
#include <jpeglib.h>
#include <stdlib.h>
#include <stdint.h>
#include <string.h>
#include <inttypes.h>
// Read the complete entropy stream and decode every scanline. Faults, including
// a synthesized end-of-image from truncated input, are not accepted.
int main(int argc,char**argv){
 if(argc!=4)return 2;
 FILE *f=fopen(argv[1],"rb"); if(!f)return 2;
 struct jpeg_decompress_struct j; struct jpeg_error_mgr e; j.err=jpeg_std_error(&e);
 jpeg_create_decompress(&j); jpeg_stdio_src(&j,f);
 jpeg_save_markers(&j,JPEG_APP0+1,0xffff); jpeg_save_markers(&j,JPEG_APP0+2,0xffff);
 if(jpeg_read_header(&j,TRUE)!=JPEG_HEADER_OK)return 2;
 if(j.image_width!=strtoul(argv[2],0,10)||j.image_height!=strtoul(argv[3],0,10))return 3;
 int sampling=1; for(int c=0;c<j.num_components;c++)if(j.comp_info[c].h_samp_factor!=1||j.comp_info[c].v_samp_factor!=1)sampling=0;
 unsigned char*icc=0;unsigned icc_size=0;
 if(!jpeg_read_icc_profile(&j,&icc,&icc_size)||icc_size<128)return 4;
 free(icc);int exif=0;
 for(jpeg_saved_marker_ptr m=j.marker_list;m;m=m->next) if(m->marker==JPEG_APP0+1&&m->data_length>=6&&!memcmp(m->data,"Exif\0\0",6))exif=m->data_length;
 j.out_color_space=JCS_RGB; jpeg_start_decompress(&j);
 size_t n=(size_t)j.output_width*3;
 unsigned char* row=malloc(n); if(!row)return 2;
 uint64_t sum[3]={0,0,0},hash=UINT64_C(14695981039346656037),prev=0; unsigned repeat=0,flat=0;
 for(unsigned y=0;y<j.output_height;y++){
   if(jpeg_read_scanlines(&j,&row,1)!=1)return 5;
   uint64_t rh=UINT64_C(14695981039346656037);
   unsigned count=0;
   for(size_t x=0;x<n;x+=3){
     for(unsigned k=0;k<3;k++){sum[k]+=row[x+k];rh=(rh^row[x+k])*UINT64_C(1099511628211);}
     if(x && (row[x]!=row[x-3]||row[x+1]!=row[x-2]||row[x+2]!=row[x-1]))count++;
   }
   if(!count)flat++;
   if(y && prev==rh)repeat++;
   prev=rh;hash=(hash^rh)*UINT64_C(1099511628211);
 }
 if(!jpeg_finish_decompress(&j))return 5;
 double pix=(double)j.output_width*j.output_height;
 printf("%ux%u %.3fMP, 4:4:4=%d, ICC=%u B, Exif=%d B, warnings=%ld, row-flat=%u row-repeat=%u, RGB mean %.2f %.2f %.2f, RGB row hash %016" PRIx64 "\n",j.output_width,j.output_height,pix/1e6,sampling,icc_size,exif,e.num_warnings,flat,repeat,sum[0]/pix,sum[1]/pix,sum[2]/pix,hash);
 int rc=(e.num_warnings||!sampling)?6:0; jpeg_destroy_decompress(&j); free(row); fclose(f); return rc;
}
