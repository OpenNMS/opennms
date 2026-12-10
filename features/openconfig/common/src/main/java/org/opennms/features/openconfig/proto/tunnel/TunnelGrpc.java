/*
 * Licensed to The OpenNMS Group, Inc (TOG) under one or more
 * contributor license agreements.  See the LICENSE.md file
 * distributed with this work for additional information
 * regarding copyright ownership.
 *
 * TOG licenses this file to You under the GNU Affero General
 * Public License Version 3 (the "License") or (at your option)
 * any later version.  You may not use this file except in
 * compliance with the License.  You may obtain a copy of the
 * License at:
 *
 *      https://www.gnu.org/licenses/agpl-3.0.txt
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND,
 * either express or implied.  See the License for the specific
 * language governing permissions and limitations under the
 * License.
 */
package org.opennms.features.openconfig.proto.tunnel;

import static io.grpc.MethodDescriptor.generateFullMethodName;

/**
 */
@io.grpc.stub.annotations.GrpcGenerated
public final class TunnelGrpc {

  private TunnelGrpc() {}

  public static final java.lang.String SERVICE_NAME = "grpctunnel.Tunnel";

  // Static method descriptors that strictly reflect the proto.
  private static volatile io.grpc.MethodDescriptor<org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.RegisterOp,
      org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.RegisterOp> getRegisterMethod;

  @io.grpc.stub.annotations.RpcMethod(
      fullMethodName = SERVICE_NAME + '/' + "Register",
      requestType = org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.RegisterOp.class,
      responseType = org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.RegisterOp.class,
      methodType = io.grpc.MethodDescriptor.MethodType.BIDI_STREAMING)
  public static io.grpc.MethodDescriptor<org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.RegisterOp,
      org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.RegisterOp> getRegisterMethod() {
    io.grpc.MethodDescriptor<org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.RegisterOp, org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.RegisterOp> getRegisterMethod;
    if ((getRegisterMethod = TunnelGrpc.getRegisterMethod) == null) {
      synchronized (TunnelGrpc.class) {
        if ((getRegisterMethod = TunnelGrpc.getRegisterMethod) == null) {
          TunnelGrpc.getRegisterMethod = getRegisterMethod =
              io.grpc.MethodDescriptor.<org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.RegisterOp, org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.RegisterOp>newBuilder()
              .setType(io.grpc.MethodDescriptor.MethodType.BIDI_STREAMING)
              .setFullMethodName(generateFullMethodName(SERVICE_NAME, "Register"))
              .setSampledToLocalTracing(true)
              .setRequestMarshaller(io.grpc.protobuf.ProtoUtils.marshaller(
                  org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.RegisterOp.getDefaultInstance()))
              .setResponseMarshaller(io.grpc.protobuf.ProtoUtils.marshaller(
                  org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.RegisterOp.getDefaultInstance()))
              .setSchemaDescriptor(new TunnelMethodDescriptorSupplier("Register"))
              .build();
        }
      }
    }
    return getRegisterMethod;
  }

  private static volatile io.grpc.MethodDescriptor<org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.Data,
      org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.Data> getTunnelMethod;

  @io.grpc.stub.annotations.RpcMethod(
      fullMethodName = SERVICE_NAME + '/' + "Tunnel",
      requestType = org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.Data.class,
      responseType = org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.Data.class,
      methodType = io.grpc.MethodDescriptor.MethodType.BIDI_STREAMING)
  public static io.grpc.MethodDescriptor<org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.Data,
      org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.Data> getTunnelMethod() {
    io.grpc.MethodDescriptor<org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.Data, org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.Data> getTunnelMethod;
    if ((getTunnelMethod = TunnelGrpc.getTunnelMethod) == null) {
      synchronized (TunnelGrpc.class) {
        if ((getTunnelMethod = TunnelGrpc.getTunnelMethod) == null) {
          TunnelGrpc.getTunnelMethod = getTunnelMethod =
              io.grpc.MethodDescriptor.<org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.Data, org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.Data>newBuilder()
              .setType(io.grpc.MethodDescriptor.MethodType.BIDI_STREAMING)
              .setFullMethodName(generateFullMethodName(SERVICE_NAME, "Tunnel"))
              .setSampledToLocalTracing(true)
              .setRequestMarshaller(io.grpc.protobuf.ProtoUtils.marshaller(
                  org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.Data.getDefaultInstance()))
              .setResponseMarshaller(io.grpc.protobuf.ProtoUtils.marshaller(
                  org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.Data.getDefaultInstance()))
              .setSchemaDescriptor(new TunnelMethodDescriptorSupplier("Tunnel"))
              .build();
        }
      }
    }
    return getTunnelMethod;
  }

  /**
   * Creates a new async stub that supports all call types for the service
   */
  public static TunnelStub newStub(io.grpc.Channel channel) {
    io.grpc.stub.AbstractStub.StubFactory<TunnelStub> factory =
      new io.grpc.stub.AbstractStub.StubFactory<TunnelStub>() {
        @java.lang.Override
        public TunnelStub newStub(io.grpc.Channel channel, io.grpc.CallOptions callOptions) {
          return new TunnelStub(channel, callOptions);
        }
      };
    return TunnelStub.newStub(factory, channel);
  }

  /**
   * Creates a new blocking-style stub that supports all types of calls on the service
   */
  public static TunnelBlockingV2Stub newBlockingV2Stub(
      io.grpc.Channel channel) {
    io.grpc.stub.AbstractStub.StubFactory<TunnelBlockingV2Stub> factory =
      new io.grpc.stub.AbstractStub.StubFactory<TunnelBlockingV2Stub>() {
        @java.lang.Override
        public TunnelBlockingV2Stub newStub(io.grpc.Channel channel, io.grpc.CallOptions callOptions) {
          return new TunnelBlockingV2Stub(channel, callOptions);
        }
      };
    return TunnelBlockingV2Stub.newStub(factory, channel);
  }

  /**
   * Creates a new blocking-style stub that supports unary and streaming output calls on the service
   */
  public static TunnelBlockingStub newBlockingStub(
      io.grpc.Channel channel) {
    io.grpc.stub.AbstractStub.StubFactory<TunnelBlockingStub> factory =
      new io.grpc.stub.AbstractStub.StubFactory<TunnelBlockingStub>() {
        @java.lang.Override
        public TunnelBlockingStub newStub(io.grpc.Channel channel, io.grpc.CallOptions callOptions) {
          return new TunnelBlockingStub(channel, callOptions);
        }
      };
    return TunnelBlockingStub.newStub(factory, channel);
  }

  /**
   * Creates a new ListenableFuture-style stub that supports unary calls on the service
   */
  public static TunnelFutureStub newFutureStub(
      io.grpc.Channel channel) {
    io.grpc.stub.AbstractStub.StubFactory<TunnelFutureStub> factory =
      new io.grpc.stub.AbstractStub.StubFactory<TunnelFutureStub>() {
        @java.lang.Override
        public TunnelFutureStub newStub(io.grpc.Channel channel, io.grpc.CallOptions callOptions) {
          return new TunnelFutureStub(channel, callOptions);
        }
      };
    return TunnelFutureStub.newStub(factory, channel);
  }

  /**
   */
  public interface AsyncService {

    /**
     * <pre>
     * Register is used to register targets reachable via either the client
     * or server and request new Tunnel RPC invocations.
     * </pre>
     */
    default io.grpc.stub.StreamObserver<org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.RegisterOp> register(
        io.grpc.stub.StreamObserver<org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.RegisterOp> responseObserver) {
      return io.grpc.stub.ServerCalls.asyncUnimplementedStreamingCall(getRegisterMethod(), responseObserver);
    }

    /**
     * <pre>
     * Tunnel allows the tunnel client and server to create a bidirectional stream
     * in which data can be forwarded.
     * </pre>
     */
    default io.grpc.stub.StreamObserver<org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.Data> tunnel(
        io.grpc.stub.StreamObserver<org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.Data> responseObserver) {
      return io.grpc.stub.ServerCalls.asyncUnimplementedStreamingCall(getTunnelMethod(), responseObserver);
    }
  }

  /**
   * Base class for the server implementation of the service Tunnel.
   */
  public static abstract class TunnelImplBase
      implements io.grpc.BindableService, AsyncService {

    @java.lang.Override public final io.grpc.ServerServiceDefinition bindService() {
      return TunnelGrpc.bindService(this);
    }
  }

  /**
   * A stub to allow clients to do asynchronous rpc calls to service Tunnel.
   */
  public static final class TunnelStub
      extends io.grpc.stub.AbstractAsyncStub<TunnelStub> {
    private TunnelStub(
        io.grpc.Channel channel, io.grpc.CallOptions callOptions) {
      super(channel, callOptions);
    }

    @java.lang.Override
    protected TunnelStub build(
        io.grpc.Channel channel, io.grpc.CallOptions callOptions) {
      return new TunnelStub(channel, callOptions);
    }

    /**
     * <pre>
     * Register is used to register targets reachable via either the client
     * or server and request new Tunnel RPC invocations.
     * </pre>
     */
    public io.grpc.stub.StreamObserver<org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.RegisterOp> register(
        io.grpc.stub.StreamObserver<org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.RegisterOp> responseObserver) {
      return io.grpc.stub.ClientCalls.asyncBidiStreamingCall(
          getChannel().newCall(getRegisterMethod(), getCallOptions()), responseObserver);
    }

    /**
     * <pre>
     * Tunnel allows the tunnel client and server to create a bidirectional stream
     * in which data can be forwarded.
     * </pre>
     */
    public io.grpc.stub.StreamObserver<org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.Data> tunnel(
        io.grpc.stub.StreamObserver<org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.Data> responseObserver) {
      return io.grpc.stub.ClientCalls.asyncBidiStreamingCall(
          getChannel().newCall(getTunnelMethod(), getCallOptions()), responseObserver);
    }
  }

  /**
   * A stub to allow clients to do synchronous rpc calls to service Tunnel.
   */
  public static final class TunnelBlockingV2Stub
      extends io.grpc.stub.AbstractBlockingStub<TunnelBlockingV2Stub> {
    private TunnelBlockingV2Stub(
        io.grpc.Channel channel, io.grpc.CallOptions callOptions) {
      super(channel, callOptions);
    }

    @java.lang.Override
    protected TunnelBlockingV2Stub build(
        io.grpc.Channel channel, io.grpc.CallOptions callOptions) {
      return new TunnelBlockingV2Stub(channel, callOptions);
    }

    /**
     * <pre>
     * Register is used to register targets reachable via either the client
     * or server and request new Tunnel RPC invocations.
     * </pre>
     */
    @io.grpc.ExperimentalApi("https://github.com/grpc/grpc-java/issues/10918")
    public io.grpc.stub.BlockingClientCall<org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.RegisterOp, org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.RegisterOp>
        register() {
      return io.grpc.stub.ClientCalls.blockingBidiStreamingCall(
          getChannel(), getRegisterMethod(), getCallOptions());
    }

    /**
     * <pre>
     * Tunnel allows the tunnel client and server to create a bidirectional stream
     * in which data can be forwarded.
     * </pre>
     */
    @io.grpc.ExperimentalApi("https://github.com/grpc/grpc-java/issues/10918")
    public io.grpc.stub.BlockingClientCall<org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.Data, org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.Data>
        tunnel() {
      return io.grpc.stub.ClientCalls.blockingBidiStreamingCall(
          getChannel(), getTunnelMethod(), getCallOptions());
    }
  }

  /**
   * A stub to allow clients to do limited synchronous rpc calls to service Tunnel.
   */
  public static final class TunnelBlockingStub
      extends io.grpc.stub.AbstractBlockingStub<TunnelBlockingStub> {
    private TunnelBlockingStub(
        io.grpc.Channel channel, io.grpc.CallOptions callOptions) {
      super(channel, callOptions);
    }

    @java.lang.Override
    protected TunnelBlockingStub build(
        io.grpc.Channel channel, io.grpc.CallOptions callOptions) {
      return new TunnelBlockingStub(channel, callOptions);
    }
  }

  /**
   * A stub to allow clients to do ListenableFuture-style rpc calls to service Tunnel.
   */
  public static final class TunnelFutureStub
      extends io.grpc.stub.AbstractFutureStub<TunnelFutureStub> {
    private TunnelFutureStub(
        io.grpc.Channel channel, io.grpc.CallOptions callOptions) {
      super(channel, callOptions);
    }

    @java.lang.Override
    protected TunnelFutureStub build(
        io.grpc.Channel channel, io.grpc.CallOptions callOptions) {
      return new TunnelFutureStub(channel, callOptions);
    }
  }

  private static final int METHODID_REGISTER = 0;
  private static final int METHODID_TUNNEL = 1;

  private static final class MethodHandlers<Req, Resp> implements
      io.grpc.stub.ServerCalls.UnaryMethod<Req, Resp>,
      io.grpc.stub.ServerCalls.ServerStreamingMethod<Req, Resp>,
      io.grpc.stub.ServerCalls.ClientStreamingMethod<Req, Resp>,
      io.grpc.stub.ServerCalls.BidiStreamingMethod<Req, Resp> {
    private final AsyncService serviceImpl;
    private final int methodId;

    MethodHandlers(AsyncService serviceImpl, int methodId) {
      this.serviceImpl = serviceImpl;
      this.methodId = methodId;
    }

    @java.lang.Override
    @java.lang.SuppressWarnings("unchecked")
    public void invoke(Req request, io.grpc.stub.StreamObserver<Resp> responseObserver) {
      switch (methodId) {
        default:
          throw new AssertionError();
      }
    }

    @java.lang.Override
    @java.lang.SuppressWarnings("unchecked")
    public io.grpc.stub.StreamObserver<Req> invoke(
        io.grpc.stub.StreamObserver<Resp> responseObserver) {
      switch (methodId) {
        case METHODID_REGISTER:
          return (io.grpc.stub.StreamObserver<Req>) serviceImpl.register(
              (io.grpc.stub.StreamObserver<org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.RegisterOp>) responseObserver);
        case METHODID_TUNNEL:
          return (io.grpc.stub.StreamObserver<Req>) serviceImpl.tunnel(
              (io.grpc.stub.StreamObserver<org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.Data>) responseObserver);
        default:
          throw new AssertionError();
      }
    }
  }

  public static final io.grpc.ServerServiceDefinition bindService(AsyncService service) {
    return io.grpc.ServerServiceDefinition.builder(getServiceDescriptor())
        .addMethod(
          getRegisterMethod(),
          io.grpc.stub.ServerCalls.asyncBidiStreamingCall(
            new MethodHandlers<
              org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.RegisterOp,
              org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.RegisterOp>(
                service, METHODID_REGISTER)))
        .addMethod(
          getTunnelMethod(),
          io.grpc.stub.ServerCalls.asyncBidiStreamingCall(
            new MethodHandlers<
              org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.Data,
              org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.Data>(
                service, METHODID_TUNNEL)))
        .build();
  }

  private static abstract class TunnelBaseDescriptorSupplier
      implements io.grpc.protobuf.ProtoFileDescriptorSupplier, io.grpc.protobuf.ProtoServiceDescriptorSupplier {
    TunnelBaseDescriptorSupplier() {}

    @java.lang.Override
    public com.google.protobuf.Descriptors.FileDescriptor getFileDescriptor() {
      return org.opennms.features.openconfig.proto.tunnel.GrpcTunnel.getDescriptor();
    }

    @java.lang.Override
    public com.google.protobuf.Descriptors.ServiceDescriptor getServiceDescriptor() {
      return getFileDescriptor().findServiceByName("Tunnel");
    }
  }

  private static final class TunnelFileDescriptorSupplier
      extends TunnelBaseDescriptorSupplier {
    TunnelFileDescriptorSupplier() {}
  }

  private static final class TunnelMethodDescriptorSupplier
      extends TunnelBaseDescriptorSupplier
      implements io.grpc.protobuf.ProtoMethodDescriptorSupplier {
    private final java.lang.String methodName;

    TunnelMethodDescriptorSupplier(java.lang.String methodName) {
      this.methodName = methodName;
    }

    @java.lang.Override
    public com.google.protobuf.Descriptors.MethodDescriptor getMethodDescriptor() {
      return getServiceDescriptor().findMethodByName(methodName);
    }
  }

  private static volatile io.grpc.ServiceDescriptor serviceDescriptor;

  public static io.grpc.ServiceDescriptor getServiceDescriptor() {
    io.grpc.ServiceDescriptor result = serviceDescriptor;
    if (result == null) {
      synchronized (TunnelGrpc.class) {
        result = serviceDescriptor;
        if (result == null) {
          serviceDescriptor = result = io.grpc.ServiceDescriptor.newBuilder(SERVICE_NAME)
              .setSchemaDescriptor(new TunnelFileDescriptorSupplier())
              .addMethod(getRegisterMethod())
              .addMethod(getTunnelMethod())
              .build();
        }
      }
    }
    return result;
  }
}
