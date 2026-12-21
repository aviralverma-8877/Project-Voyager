#include <unity.h>
#include <core/gps_fix.h>
#include <stdio.h>
void setUp() {}
void tearDown() {}
static void sentence(GpsFix& fix, const char* body, uint32_t now) {
    uint8_t sum=0;
    fix.feed('$',now);
    for (; *body; body++) { sum ^= *body; fix.feed(*body,now); }
    char end[6];
    snprintf(end,sizeof(end),"*%02X\r\n",sum);
    for (char c : end) fix.feed(c,now);
}
void rmc() {
    GpsFix g;
    TEST_ASSERT_FALSE(g.fresh(0));
    sentence(g,"GPRMC,123519,A,4807.038,N,01131.000,E,022.4,084.4,230394,,,A",100);
    TEST_ASSERT_TRUE(g.fresh(120));
    TEST_ASSERT_EQUAL_INT32(48117300,g.lat);
    TEST_ASSERT_EQUAL_INT32(11516667,g.lon);
    sentence(g,"GNRMC,123520,V,,,,,,,",1100);
    TEST_ASSERT_FALSE(g.fresh(1100));
}
void gga() {
    GpsFix g;
    sentence(g,"GNGGA,123519,3345.000,S,15112.000,W,1,08,0.9,0,M",UINT32_MAX-100);
    TEST_ASSERT_TRUE(g.fresh(100));
    TEST_ASSERT_EQUAL_INT32(-33750000,g.lat);
    TEST_ASSERT_EQUAL_INT32(-151200000,g.lon);
    TEST_ASSERT_FALSE(g.fresh(5100));
}
void invalid() {
    GpsFix g;
    for (char c : "$GPRMC,123519,A,4807.038,N,01131.000,E,0*FF\r\n") g.feed(c,20);
    TEST_ASSERT_FALSE(g.fresh(21));
    sentence(g,"GPGGA,123519,4807.038,N,01131.000,E,0",30);
    TEST_ASSERT_FALSE(g.fresh(31));
    sentence(g,"GPRMC,123519,A,4860.001,N,01131.000,E",40);
    TEST_ASSERT_FALSE(g.fresh(41));
    sentence(g,"GPRMC,123519,A,4800.001,N,18100.000,E",50);
    TEST_ASSERT_FALSE(g.fresh(51));
}
int main() {
    UNITY_BEGIN();
    RUN_TEST(rmc);
    RUN_TEST(gga);
    RUN_TEST(invalid);
    return UNITY_END();
}
