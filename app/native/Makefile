# Invoke from android/ with env.sh sourced
OPUS := $(TOOLS)/opus-1.5.2
include $(OPUS)/celt_sources.mk
include $(OPUS)/silk_sources.mk
include $(OPUS)/opus_sources.mk
W := $(TOOLS)/wake
F := $(W)/tensorflow/lite/experimental/microfrontend/lib
K := $(W)/kissfft-131.1.0
TC := $(NDK)/toolchains/llvm/prebuilt/linux-x86_64/bin
ifeq ($(ABI),armeabi-v7a)
TARGET = armv7a-linux-androideabi19
else ifeq ($(ABI),x86)
TARGET = i686-linux-android19
else
$(error Unknown test architecture)
endif
CC := $(TC)/$(TARGET)-clang
OUT := out/native/$(ABI)
LIB := out/apk/lib/$(ABI)/libtrio.so
O_SRCS := $(OPUS_SOURCES) $(OPUS_SOURCES_FLOAT) $(CELT_SOURCES) $(SILK_SOURCES) $(SILK_SOURCES_FLOAT)
O_OBJS := $(patsubst %.c,$(OUT)/opus/%.o,$(O_SRCS))
F_OBJS := $(patsubst $(F)/%.c,$(OUT)/%.o,$(wildcard $(F)/*.c)) $(OUT)/fft.o $(OUT)/fft_util.o $(OUT)/kiss_fft.o $(OUT)/kiss_fftr.o
FLAGS := -O2 -fPIC -fvisibility=hidden -ffunction-sections -fdata-sections -fno-strict-aliasing -I$(W) -I$(OPUS)/include
.DEFAULT_GOAL := $(LIB)
include native/wake.mk
$(LIB): $(T_OBJS) $(O_OBJS) $(F_OBJS) $(OUT)/bridge.o
	@mkdir -p $(@D)
	$(CXX) -static-libstdc++ -shared -Wl,--gc-sections,--no-undefined,-soname,libtrio.so,-z,relro,-z,now -o $@ $^ -lm
	$(TC)/llvm-strip -s $@
$(OUT)/opus/%.o: $(OPUS)/%.c
	@mkdir -p $(@D)
	$(CC) $(FLAGS) -I$(OPUS) -I$(OPUS)/celt -I$(OPUS)/silk -I$(OPUS)/silk/float -DOPUS_BUILD -DVAR_ARRAYS -Wno-\#warnings -c $< -o $@
$(OUT)/%.o: $(F)/%.c
	@mkdir -p $(@D)
	$(CC) $(FLAGS) -c $< -o $@
$(OUT)/%.o: $(F)/%.cc
	@mkdir -p $(@D)
	$(CC) $(FLAGS) -I$(K) -fno-exceptions -fno-rtti -c $< -o $@
$(OUT)/%.o: $(K)/%.c
	@mkdir -p $(@D)
	$(CC) $(FLAGS) -I$(K) -DFIXED_POINT=16 -c $< -o $@
$(OUT)/bridge.o: native/bridge.c
	@mkdir -p $(@D)
	$(CC) $(FLAGS) -Wall -Werror -c $< -o $@
