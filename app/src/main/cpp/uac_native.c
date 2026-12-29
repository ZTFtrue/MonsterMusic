#include <jni.h>
#include <linux/usbdevice_fs.h>
#include <sys/ioctl.h>
#include <stdlib.h>
#include <string.h>
#include <stdint.h>
#include <errno.h>

typedef struct {
    int fd;
    int endpoint_addr;
    int max_packet_size;
    int sample_rate;
    int channels;
    int bit_depth;      // 16, 24, 32
    int subframe_bytes; // 2, 3, 4
    int packets_per_urb;
    uint8_t* urb_buffer;
    size_t urb_buffer_bytes;
} UacUsbStream;

JNIEXPORT jlong JNICALL
Java_com_ztftrue_music_play_UsbUacDriver_nativeOpenStream(
        JNIEnv *env, jobject thiz, jint fd, jint endpoint_addr, jint max_packet_size,
        jint sample_rate, jint channels, jint bit_depth, jint subframe_bytes) {
    (void)env;
    (void)thiz;
    if (fd < 0 || max_packet_size <= 0 || sample_rate <= 0 || channels <= 0) return 0;

    UacUsbStream* s = (UacUsbStream*)calloc(1, sizeof(UacUsbStream));
    if (!s) return 0;
    s->fd = fd;
    s->endpoint_addr = endpoint_addr;
    s->max_packet_size = max_packet_size;
    s->sample_rate = sample_rate;
    s->channels = channels;
    s->bit_depth = bit_depth;
    s->subframe_bytes = subframe_bytes;
    s->packets_per_urb = 8;
    s->urb_buffer_bytes = (size_t)max_packet_size * (size_t)s->packets_per_urb;
    s->urb_buffer = (uint8_t*)calloc(1, s->urb_buffer_bytes);
    if (!s->urb_buffer) {
        free(s);
        return 0;
    }
    return (jlong)(intptr_t)s;
}

JNIEXPORT jint JNICALL
Java_com_ztftrue_music_play_UsbUacDriver_nativeSubmitIsoPacket(
        JNIEnv *env, jobject thiz, jlong handle, jbyteArray pcm_data, jint byte_len) {
    (void)thiz;
    if (handle == 0 || !pcm_data || byte_len <= 0) return -1;
    UacUsbStream* s = (UacUsbStream*)(intptr_t)handle;

    int copy_len = byte_len < (int)s->urb_buffer_bytes ? byte_len : (int)s->urb_buffer_bytes;
    (*env)->GetByteArrayRegion(env, pcm_data, 0, copy_len, (jbyte*)s->urb_buffer);

    size_t urb_size = sizeof(struct usbdevfs_urb) + (size_t)s->packets_per_urb * sizeof(struct usbdevfs_iso_packet_desc);
    struct usbdevfs_urb* urb = (struct usbdevfs_urb*)calloc(1, urb_size);
    if (!urb) return -ENOMEM;

    urb->type = USBDEVFS_URB_TYPE_ISO;
    urb->endpoint = (unsigned char)s->endpoint_addr;
    urb->status = 0;
    urb->flags = USBDEVFS_URB_ISO_ASAP;
    urb->buffer = s->urb_buffer;
    urb->buffer_length = copy_len;
    urb->number_of_packets = s->packets_per_urb;

    int per_pkt = copy_len / s->packets_per_urb;
    int rem = copy_len % s->packets_per_urb;
    for (int i = 0; i < s->packets_per_urb; i++) {
        urb->iso_frame_desc[i].length = (unsigned int)(per_pkt + (i == s->packets_per_urb - 1 ? rem : 0));
    }

    int rc = ioctl(s->fd, USBDEVFS_SUBMITURB, urb);
    if (rc < 0) {
        int err = errno;
        free(urb);
        return -err;
    }

    struct usbdevfs_urb* reaped = NULL;
    int rc_reap = ioctl(s->fd, USBDEVFS_REAPURB, &reaped);
    free(urb);
    return (rc_reap < 0) ? -errno : copy_len;
}

JNIEXPORT void JNICALL
Java_com_ztftrue_music_play_UsbUacDriver_nativeCloseStream(JNIEnv *env, jobject thiz, jlong handle) {
    (void)env;
    (void)thiz;
    if (handle == 0) return;
    UacUsbStream* s = (UacUsbStream*)(intptr_t)handle;
    free(s->urb_buffer);
    free(s);
}
