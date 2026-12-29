TFLM := $(W)/tflm
MICRO := $(TFLM)/tensorflow/lite/micro
CXX := $(TC)/$(TARGET)-clang++
KERNELS := assign_variable call_once concatenation conv conv_common depthwise_conv depthwise_conv_common fully_connected fully_connected_common kernel_util logistic logistic_common quantize quantize_common read_variable reshape reshape_common split_v strided_slice strided_slice_common var_handle internal/common internal/portable_tensor_utils internal/quantization_util internal/tensor_ctypes
CORE := debug_log flatbuffer_conversions flatbuffer_utils memory_helpers micro_allocation_info micro_allocator micro_common micro_context micro_interpreter micro_interpreter_context micro_interpreter_graph micro_log micro_op_resolver micro_profiler micro_resource_variable micro_time micro_utils system_setup memory_planner/greedy_memory_planner memory_planner/linear_memory_planner arena_allocator/single_arena_buffer_allocator arena_allocator/non_persistent_arena_buffer_allocator arena_allocator/persistent_arena_buffer_allocator
T_OBJS := $(addprefix $(OUT)/micro/,$(addsuffix .o,$(CORE) $(addprefix kernels/,$(KERNELS)))) $(OUT)/wake.o
CXXFLAGS := $(FLAGS) -Oz -std=gnu++17 -fno-rtti -fno-exceptions -fno-unwind-tables -I$(TFLM) -I$(TFLM)/third_party/flatbuffers/include -DTF_LITE_STATIC_MEMORY -DTF_LITE_DISABLE_X86_NEON -DFLATBUFFERS_LOCALE_INDEPENDENT=0 -DFLATBUFFERS_PREFER_PRINTF=1
$(OUT)/micro/%.o: $(MICRO)/%.cc
	@mkdir -p $(@D)
	$(CXX) $(CXXFLAGS) -c $< -o $@
$(OUT)/wake.o: native/wake.cc
	@mkdir -p $(@D)
	$(CXX) $(CXXFLAGS) -c $< -o $@
