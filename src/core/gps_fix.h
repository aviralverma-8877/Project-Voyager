#pragma once
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <math.h>

// Bounded NMEA 0183 reader. Accept any talker, including GP and GN.
class GpsFix {
    char sentence[100] = {};
    size_t used = 0;
    uint32_t received = 0;
    bool valid = false;

    static bool coordinate(const char* s, const char* side, bool latitude, int32_t& result) {
        const size_t digits = latitude ? 4 : 5;
        if (strlen(s) < digits || strlen(side) != 1 ||
            !strchr(latitude ? "NS" : "EW", side[0])) return false;
        for (size_t i=0; s[i]; ++i) {
            if (i == digits) {
                if (s[i] != '.' || !s[i+1]) return false;
            } else if (s[i] < '0' || s[i] > '9') return false;
        }
        double raw = atof(s);
        int deg = int(raw / 100);
        double minutes = raw - 100 * deg;
        double value = deg + minutes / 60;
        if (minutes >= 60 || value > (latitude ? 90 : 180)) return false;
        result = lround(value * 1000000);
        if (*side == 'S' || *side == 'W') result = -result;
        return true;
    }

    void parse(uint32_t now) {
        char* star = strchr(sentence,'*');
        if (!star || strlen(star+1) != 2 || strspn(star+1,"0123456789abcdefABCDEF") != 2) return;
        uint8_t sum = 0;
        for (char* p=sentence; p<star; p++) sum ^= *p;
        if (sum != strtol(star+1,nullptr,16)) return;
        *star = 0;
        char* rest = sentence;
        char* fields[7];
        for (char*& field : fields)
            if (!(field = strsep(&rest,","))) return;
        if (strlen(fields[0]) != 5) return;
        bool rmc = !strcmp(fields[0]+2,"RMC");
        if (!rmc && strcmp(fields[0]+2,"GGA")) return;
        int i = rmc ? 3 : 2;
        valid = (rmc ? !strcmp(fields[2],"A") :
                (strlen(fields[6]) == 1 && strchr("12345",fields[6][0]))) &&
            coordinate(fields[i],fields[i+1],true,lat) &&
            coordinate(fields[i+2],fields[i+3],false,lon);
        received = now;
    }
public:
    int32_t lat = 0, lon = 0;
    void feed(char c, uint32_t now) {
        if (c == '$') { used = 1; return; }
        if (!used) return;
        if (c == '\r' || c == '\n') {
            sentence[used-1] = 0;
            used = 0;
            parse(now);
        } else if (used >= sizeof(sentence) || c < 32 || c > 126) used = 0;
        else sentence[used++ - 1] = c;
    }
    bool fresh(uint32_t now) {
        if (now - received > 5000) valid = false;
        return valid;
    }
};
