#include <jni.h>
#include <stdio.h>
#include <stdlib.h>
#include <stdint.h>
#include <setjmp.h>
#include <jpeglib.h>
#include <jerror.h>

#define CHUNK 65536

typedef struct {
  struct jpeg_error_mgr manager;
  jmp_buf jump;
  char message[JMSG_LENGTH_MAX];
} Error;

typedef struct {
  struct jpeg_compress_struct jpeg;
  Error error;
  struct jpeg_destination_mgr destination;
  JNIEnv *env;
  jobject output;
  jbyteArray bytes;
  jmethodID write;
  JOCTET buffer[CHUNK];
  JSAMPLE *rgb;
} Encoder;

static void throw_io(JNIEnv *env, const char *message) {
  if ((*env)->ExceptionCheck(env)) return;
  jclass type = (*env)->FindClass(env, "java/io/IOException");
  if (type) (*env)->ThrowNew(env, type, message);
}

static void fail(j_common_ptr jpeg) {
  Error *error = (Error *)jpeg->err;
  (*jpeg->err->format_message)(jpeg, error->message);
  longjmp(error->jump, 1);
}

static void send_bytes(Encoder *encoder, size_t size) {
  JNIEnv *env = encoder->env;
  (*env)->SetByteArrayRegion(env, encoder->bytes, 0, (jsize)size,
                            (const jbyte *)encoder->buffer);
  if (!(*env)->ExceptionCheck(env))
    (*env)->CallVoidMethod(env, encoder->output, encoder->write,
                          encoder->bytes, 0, (jint)size);
  if ((*env)->ExceptionCheck(env)) ERREXIT(&encoder->jpeg, JERR_FILE_WRITE);
}

static void init_destination(j_compress_ptr jpeg) {
  Encoder *encoder = (Encoder *)jpeg;
  encoder->destination.next_output_byte = encoder->buffer;
  encoder->destination.free_in_buffer = CHUNK;
}

static boolean empty_destination(j_compress_ptr jpeg) {
  Encoder *encoder = (Encoder *)jpeg;
  send_bytes(encoder, CHUNK);
  init_destination(jpeg);
  return TRUE;
}

static void finish_destination(j_compress_ptr jpeg) {
  Encoder *encoder = (Encoder *)jpeg;
  size_t size = CHUNK - encoder->destination.free_in_buffer;
  if (size) send_bytes(encoder, size);
}

static void release(JNIEnv *env, Encoder *encoder) {
  jpeg_destroy_compress(&encoder->jpeg);
  if (encoder->output) (*env)->DeleteGlobalRef(env, encoder->output);
  if (encoder->bytes) (*env)->DeleteGlobalRef(env, encoder->bytes);
  free(encoder->rgb);
  free(encoder);
}

JNIEXPORT jlong JNICALL
Java_com_luma_camera_JpegWriter_create(JNIEnv *env, jclass type, jobject output,
                                       jint width, jint height, jint quality) {
  (void)type;
  Encoder *encoder = calloc(1, sizeof(Encoder));
  if (!encoder) {
    throw_io(env, "Not enough memory for JPEG encoder");
    return 0;
  }
  encoder->env = env;
  encoder->jpeg.err = jpeg_std_error(&encoder->error.manager);
  encoder->error.manager.error_exit = fail;
  if (setjmp(encoder->error.jump)) {
    throw_io(env, encoder->error.message);
    release(env, encoder);
    return 0;
  }
  jpeg_create_compress(&encoder->jpeg);
  encoder->output = (*env)->NewGlobalRef(env, output);
  jbyteArray bytes = (*env)->NewByteArray(env, CHUNK);
  if (bytes) {
    encoder->bytes = (*env)->NewGlobalRef(env, bytes);
    (*env)->DeleteLocalRef(env, bytes);
  }
  jclass output_class = (*env)->GetObjectClass(env, output);
  encoder->write = (*env)->GetMethodID(env, output_class, "write", "([BII)V");
  (*env)->DeleteLocalRef(env, output_class);
  encoder->rgb = malloc((size_t)width * 3);
  if (!encoder->output || !encoder->bytes || !encoder->write || !encoder->rgb ||
      (*env)->ExceptionCheck(env)) {
    throw_io(env, "Cannot initialize JPEG output");
    release(env, encoder);
    return 0;
  }
  encoder->destination.init_destination = init_destination;
  encoder->destination.empty_output_buffer = empty_destination;
  encoder->destination.term_destination = finish_destination;
  encoder->jpeg.dest = &encoder->destination;
  encoder->jpeg.image_width = (JDIMENSION)width;
  encoder->jpeg.image_height = (JDIMENSION)height;
  encoder->jpeg.input_components = 3;
  encoder->jpeg.in_color_space = JCS_RGB;
  jpeg_set_defaults(&encoder->jpeg);
  jpeg_set_quality(&encoder->jpeg, quality, TRUE);
  // Preserve chroma resolution at colored edges. Never resize or subsample the photo.
  for (int i = 0; i < 3; i++) {
    encoder->jpeg.comp_info[i].h_samp_factor = 1;
    encoder->jpeg.comp_info[i].v_samp_factor = 1;
  }
  encoder->jpeg.dct_method = JDCT_ISLOW;
  // Optimized Huffman/progressive encoding can buffer a whole image's coefficients.
  encoder->jpeg.optimize_coding = FALSE;
  jpeg_start_compress(&encoder->jpeg, TRUE);
  return (jlong)(intptr_t)encoder;
}

JNIEXPORT void JNICALL
Java_com_luma_camera_JpegWriter_write(JNIEnv *env, jclass type, jlong handle,
                                      jintArray pixels, jint rows) {
  (void)type;
  Encoder *encoder = (Encoder *)(intptr_t)handle;
  encoder->env = env;
  if (rows <= 0 || rows > 16 ||
      (*env)->GetArrayLength(env, pixels) < (jsize)encoder->jpeg.image_width * rows) {
    throw_io(env, "Invalid JPEG batch");
    return;
  }
  // Copy at most 16 rows; never hold a pinned array during Java output callbacks.
  jint *copy = malloc((size_t)encoder->jpeg.image_width * rows * sizeof(jint));
  if (!copy) {
    throw_io(env, "Not enough memory for JPEG rows");
    return;
  }
  (*env)->GetIntArrayRegion(env, pixels, 0,
                           (jsize)encoder->jpeg.image_width * rows, copy);
  if ((*env)->ExceptionCheck(env)) {
    free(copy);
    return;
  }
  if (setjmp(encoder->error.jump)) {
    free(copy);
    throw_io(env, encoder->error.message);
    return;
  }
  for (int row = 0; row < rows; row++) {
    for (JDIMENSION x = 0; x < encoder->jpeg.image_width; x++) {
      jint pixel = copy[row * encoder->jpeg.image_width + x];
      encoder->rgb[x * 3] = (JSAMPLE)(pixel >> 16);
      encoder->rgb[x * 3 + 1] = (JSAMPLE)(pixel >> 8);
      encoder->rgb[x * 3 + 2] = (JSAMPLE)pixel;
    }
    JSAMPROW rgb = encoder->rgb;
    jpeg_write_scanlines(&encoder->jpeg, &rgb, 1);
  }
  free(copy);
}

JNIEXPORT void JNICALL
Java_com_luma_camera_JpegWriter_finish(JNIEnv *env, jclass type, jlong handle) {
  (void)type;
  Encoder *encoder = (Encoder *)(intptr_t)handle;
  encoder->env = env;
  if (setjmp(encoder->error.jump)) {
    throw_io(env, encoder->error.message);
    return;
  }
  jpeg_finish_compress(&encoder->jpeg);
}

JNIEXPORT void JNICALL
Java_com_luma_camera_JpegWriter_destroy(JNIEnv *env, jclass type, jlong handle) {
  (void)type;
  release(env, (Encoder *)(intptr_t)handle);
}
