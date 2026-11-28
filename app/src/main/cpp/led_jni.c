// Front LED of Concox/Inrico PoC radios (T298S): /dev/led_custom, ioctl 0x23 = red, 0x24 = green,
// int argument 1/0 (from the factory /system/lib/libLedDriver.so). On those radios setLights does not
// light the red one. Only used when the device exists and is writable.
#include <jni.h>
#include <fcntl.h>
#include <unistd.h>
#include <sys/ioctl.h>

JNIEXPORT jint JNICALL Java_ovh_adan_allstar_LedCustom_set(JNIEnv *e, jclass c, jint green, jint on) {
    int fd = open("/dev/led_custom", O_RDWR);
    if (fd < 0) return -1;
    int v = on ? 1 : 0;
    int r = ioctl(fd, green ? 0x24 : 0x23, &v);
    close(fd);
    return r;
}
