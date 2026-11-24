// zresize <in.f32> <W> <H> <out.f32> <OW> <OH> <filter>
// filter: 0 point, 1 bilinear, 2 bicubic, 3 lanczos
#include <zimg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

int main(int argc, char** argv) {
    if (argc < 8) { printf("usage: zresize in W H out OW OH filter\n"); return 2; }
    const int W = atoi(argv[2]), H = atoi(argv[3]);
    const int OW = atoi(argv[5]), OH = atoi(argv[6]);
    const int f = atoi(argv[7]);
    float* src = malloc(sizeof(float) * W * H);
    float* dst = malloc(sizeof(float) * OW * OH);
    FILE* in = fopen(argv[1], "rb");
    if (!in || fread(src, sizeof(float), (size_t)W*H, in) != (size_t)W*H) { printf("read failed\n"); return 1; }
    fclose(in);

    zimg_image_format sf, df;
    zimg_image_format_default(&sf, ZIMG_API_VERSION);
    sf.width = W; sf.height = H; sf.pixel_type = ZIMG_PIXEL_FLOAT; sf.depth = 32;
    sf.pixel_range = ZIMG_RANGE_FULL; sf.color_family = ZIMG_COLOR_GREY;
    sf.chroma_location = ZIMG_CHROMA_LEFT;
    df = sf; df.width = OW; df.height = OH;

    zimg_graph_builder_params p;
    zimg_graph_builder_params_default(&p, ZIMG_API_VERSION);
    switch (f) {
        case 0: p.resample_filter = ZIMG_RESIZE_POINT; break;
        case 1: p.resample_filter = ZIMG_RESIZE_BILINEAR; break;
        case 2: p.resample_filter = ZIMG_RESIZE_BICUBIC; break;
        default: p.resample_filter = ZIMG_RESIZE_LANCZOS; break;
    }
    zimg_filter_graph* g = zimg_filter_graph_build(&sf, &df, &p);
    if (!g) { printf("graph failed\n"); return 1; }
    size_t tmp;
    if (zimg_filter_graph_get_tmp_size(g, &tmp)) { printf("tmp size failed\n"); return 1; }
    void* t = malloc(tmp);
    if (!t) { printf("no tmp\n"); return 1; }
    zimg_image_buffer ib, ob;
    memset(&ib, 0, sizeof ib); memset(&ob, 0, sizeof ob);
    ib.version = ob.version = ZIMG_API_VERSION;
    ib.plane[0].data = src; ib.plane[0].stride = (ptrdiff_t)W * sizeof(float);
    ob.plane[0].data = dst; ob.plane[0].stride = (ptrdiff_t)OW * sizeof(float);
    ib.plane[0].mask = ob.plane[0].mask = ZIMG_BUFFER_MAX;
    if (zimg_filter_graph_process(g, (const zimg_image_buffer_const*)&ib, &ob, t, NULL, NULL, NULL, NULL)) {
        printf("process failed\n"); return 1;
    }
    zimg_filter_graph_free(g); free(t);
    FILE* out = fopen(argv[4], "wb");
    fwrite(dst, sizeof(float), (size_t)OW*OH, out);
    fclose(out);
    free(src); free(dst);
    printf("ok %dx%d -> %dx%d filter %d\n", W, H, OW, OH, f);
    return 0;
}
