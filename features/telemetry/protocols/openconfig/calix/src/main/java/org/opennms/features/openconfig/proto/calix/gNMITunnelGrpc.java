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
package org.opennms.features.openconfig.proto.calix;

import static io.grpc.MethodDescriptor.generateFullMethodName;

/**
 */
@io.grpc.stub.annotations.GrpcGenerated
public final class gNMITunnelGrpc {

  private gNMITunnelGrpc() {}

  public static final java.lang.String SERVICE_NAME = "gnmi.gNMITunnel";

  // Static method descriptors that strictly reflect the proto.
  private static volatile io.grpc.MethodDescriptor<org.opennms.features.openconfig.proto.calix.CalixGnmiTunnel.IPPacket,
      org.opennms.features.openconfig.proto.calix.CalixGnmiTunnel.IPPacket> getTunnelMethod;

  @io.grpc.stub.annotations.RpcMethod(
      fullMethodName = SERVICE_NAME + '/' + "Tunnel",
      requestType = org.opennms.features.openconfig.proto.calix.CalixGnmiTunnel.IPPacket.class,
      responseType = org.opennms.features.openconfig.proto.calix.CalixGnmiTunnel.IPPacket.class,
      methodType = io.grpc.MethodDescriptor.MethodType.BIDI_STREAMING)
  public static io.grpc.MethodDescriptor<org.opennms.features.openconfig.proto.calix.CalixGnmiTunnel.IPPacket,
      org.opennms.features.openconfig.proto.calix.CalixGnmiTunnel.IPPacket> getTunnelMethod() {
    io.grpc.MethodDescriptor<org.opennms.features.openconfig.proto.calix.CalixGnmiTunnel.IPPacket, org.opennms.features.openconfig.proto.calix.CalixGnmiTunnel.IPPacket> getTunnelMethod;
    if ((getTunnelMethod = gNMITunnelGrpc.getTunnelMethod) == null) {
      synchronized (gNMITunnelGrpc.class) {
        if ((getTunnelMethod = gNMITunnelGrpc.getTunnelMethod) == null) {
          gNMITunnelGrpc.getTunnelMethod = getTunnelMethod =
              io.grpc.MethodDescriptor.<org.opennms.features.openconfig.proto.calix.CalixGnmiTunnel.IPPacket, org.opennms.features.openconfig.proto.calix.CalixGnmiTunnel.IPPacket>newBuilder()
              .setType(io.grpc.MethodDescriptor.MethodType.BIDI_STREAMING)
              .setFullMethodName(generateFullMethodName(SERVICE_NAME, "Tunnel"))
              .setSampledToLocalTracing(true)
              .setRequestMarshaller(io.grpc.protobuf.ProtoUtils.marshaller(
                  org.opennms.features.openconfig.proto.calix.CalixGnmiTunnel.IPPacket.getDefaultInstance()))
              .setResponseMarshaller(io.grpc.protobuf.ProtoUtils.marshaller(
                  org.opennms.features.openconfig.proto.calix.CalixGnmiTunnel.IPPacket.getDefaultInstance()))
              .setSchemaDescriptor(new gNMITunnelMethodDescriptorSupplier("Tunnel"))
              .build();
        }
      }
    }
    return getTunnelMethod;
  }

  /**
   * Creates a new async stub that supports all call types for the service
   */
  public static gNMITunnelStub newStub(io.grpc.Channel channel) {
    io.grpc.stub.AbstractStub.StubFactory<gNMITunnelStub> factory =
      new io.grpc.stub.AbstractStub.StubFactory<gNMITunnelStub>() {
        @java.lang.Override
        public gNMITunnelStub newStub(io.grpc.Channel channel, io.grpc.CallOptions callOptions) {
          return new gNMITunnelStub(channel, callOptions);
        }
      };
    return gNMITunnelStub.newStub(factory, channel);
  }

  /**
   * Creates a new blocking-style stub that supports all types of calls on the service
   */
  public static gNMITunnelBlockingV2Stub newBlockingV2Stub(
      io.grpc.Channel channel) {
    io.grpc.stub.AbstractStub.StubFactory<gNMITunnelBlockingV2Stub> factory =
      new io.grpc.stub.AbstractStub.StubFactory<gNMITunnelBlockingV2Stub>() {
        @java.lang.Override
        public gNMITunnelBlockingV2Stub newStub(io.grpc.Channel channel, io.grpc.CallOptions callOptions) {
          return new gNMITunnelBlockingV2Stub(channel, callOptions);
        }
      };
    return gNMITunnelBlockingV2Stub.newStub(factory, channel);
  }

  /**
   * Creates a new blocking-style stub that supports unary and streaming output calls on the service
   */
  public static gNMITunnelBlockingStub newBlockingStub(
      io.grpc.Channel channel) {
    io.grpc.stub.AbstractStub.StubFactory<gNMITunnelBlockingStub> factory =
      new io.grpc.stub.AbstractStub.StubFactory<gNMITunnelBlockingStub>() {
        @java.lang.Override
        public gNMITunnelBlockingStub newStub(io.grpc.Channel channel, io.grpc.CallOptions callOptions) {
          return new gNMITunnelBlockingStub(channel, callOptions);
        }
      };
    return gNMITunnelBlockingStub.newStub(factory, channel);
  }

  /**
   * Creates a new ListenableFuture-style stub that supports unary calls on the service
   */
  public static gNMITunnelFutureStub newFutureStub(
      io.grpc.Channel channel) {
    io.grpc.stub.AbstractStub.StubFactory<gNMITunnelFutureStub> factory =
      new io.grpc.stub.AbstractStub.StubFactory<gNMITunnelFutureStub>() {
        @java.lang.Override
        public gNMITunnelFutureStub newStub(io.grpc.Channel channel, io.grpc.CallOptions callOptions) {
          return new gNMITunnelFutureStub(channel, callOptions);
        }
      };
    return gNMITunnelFutureStub.newStub(factory, channel);
  }

  /**
   */
  public interface AsyncService {

    /**
     */
    default io.grpc.stub.StreamObserver<org.opennms.features.openconfig.proto.calix.CalixGnmiTunnel.IPPacket> tunnel(
        io.grpc.stub.StreamObserver<org.opennms.features.openconfig.proto.calix.CalixGnmiTunnel.IPPacket> responseObserver) {
      return io.grpc.stub.ServerCalls.asyncUnimplementedStreamingCall(getTunnelMethod(), responseObserver);
    }
  }

  /**
   * Base class for the server implementation of the service gNMITunnel.
   */
  public static abstract class gNMITunnelImplBase
      implements io.grpc.BindableService, AsyncService {

    @java.lang.Override public final io.grpc.ServerServiceDefinition bindService() {
      return gNMITunnelGrpc.bindService(this);
    }
  }

  /**
   * A stub to allow clients to do asynchronous rpc calls to service gNMITunnel.
   */
  public static final class gNMITunnelStub
      extends io.grpc.stub.AbstractAsyncStub<gNMITunnelStub> {
    private gNMITunnelStub(
        io.grpc.Channel channel, io.grpc.CallOptions callOptions) {
      super(channel, callOptions);
    }

    @java.lang.Override
    protected gNMITunnelStub build(
        io.grpc.Channel channel, io.grpc.CallOptions callOptions) {
      return new gNMITunnelStub(channel, callOptions);
    }

    /**
     */
    public io.grpc.stub.StreamObserver<org.opennms.features.openconfig.proto.calix.CalixGnmiTunnel.IPPacket> tunnel(
        io.grpc.stub.StreamObserver<org.opennms.features.openconfig.proto.calix.CalixGnmiTunnel.IPPacket> responseObserver) {
      return io.grpc.stub.ClientCalls.asyncBidiStreamingCall(
          getChannel().newCall(getTunnelMethod(), getCallOptions()), responseObserver);
    }
  }

  /**
   * A stub to allow clients to do synchronous rpc calls to service gNMITunnel.
   */
  public static final class gNMITunnelBlockingV2Stub
      extends io.grpc.stub.AbstractBlockingStub<gNMITunnelBlockingV2Stub> {
    private gNMITunnelBlockingV2Stub(
        io.grpc.Channel channel, io.grpc.CallOptions callOptions) {
      super(channel, callOptions);
    }

    @java.lang.Override
    protected gNMITunnelBlockingV2Stub build(
        io.grpc.Channel channel, io.grpc.CallOptions callOptions) {
      return new gNMITunnelBlockingV2Stub(channel, callOptions);
    }

    /**
     */
    @io.grpc.ExperimentalApi("https://github.com/grpc/grpc-java/issues/10918")
    public io.grpc.stub.BlockingClientCall<org.opennms.features.openconfig.proto.calix.CalixGnmiTunnel.IPPacket, org.opennms.features.openconfig.proto.calix.CalixGnmiTunnel.IPPacket>
        tunnel() {
      return io.grpc.stub.ClientCalls.blockingBidiStreamingCall(
          getChannel(), getTunnelMethod(), getCallOptions());
    }
  }

  /**
   * A stub to allow clients to do limited synchronous rpc calls to service gNMITunnel.
   */
  public static final class gNMITunnelBlockingStub
      extends io.grpc.stub.AbstractBlockingStub<gNMITunnelBlockingStub> {
    private gNMITunnelBlockingStub(
        io.grpc.Channel channel, io.grpc.CallOptions callOptions) {
      super(channel, callOptions);
    }

    @java.lang.Override
    protected gNMITunnelBlockingStub build(
        io.grpc.Channel channel, io.grpc.CallOptions callOptions) {
      return new gNMITunnelBlockingStub(channel, callOptions);
    }
  }

  /**
   * A stub to allow clients to do ListenableFuture-style rpc calls to service gNMITunnel.
   */
  public static final class gNMITunnelFutureStub
      extends io.grpc.stub.AbstractFutureStub<gNMITunnelFutureStub> {
    private gNMITunnelFutureStub(
        io.grpc.Channel channel, io.grpc.CallOptions callOptions) {
      super(channel, callOptions);
    }

    @java.lang.Override
    protected gNMITunnelFutureStub build(
        io.grpc.Channel channel, io.grpc.CallOptions callOptions) {
      return new gNMITunnelFutureStub(channel, callOptions);
    }
  }

  private static final int METHODID_TUNNEL = 0;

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
        case METHODID_TUNNEL:
          return (io.grpc.stub.StreamObserver<Req>) serviceImpl.tunnel(
              (io.grpc.stub.StreamObserver<org.opennms.features.openconfig.proto.calix.CalixGnmiTunnel.IPPacket>) responseObserver);
        default:
          throw new AssertionError();
      }
    }
  }

  public static final io.grpc.ServerServiceDefinition bindService(AsyncService service) {
    return io.grpc.ServerServiceDefinition.builder(getServiceDescriptor())
        .addMethod(
          getTunnelMethod(),
          io.grpc.stub.ServerCalls.asyncBidiStreamingCall(
            new MethodHandlers<
              org.opennms.features.openconfig.proto.calix.CalixGnmiTunnel.IPPacket,
              org.opennms.features.openconfig.proto.calix.CalixGnmiTunnel.IPPacket>(
                service, METHODID_TUNNEL)))
        .build();
  }

  private static abstract class gNMITunnelBaseDescriptorSupplier
      implements io.grpc.protobuf.ProtoFileDescriptorSupplier, io.grpc.protobuf.ProtoServiceDescriptorSupplier {
    gNMITunnelBaseDescriptorSupplier() {}

    @java.lang.Override
    public com.google.protobuf.Descriptors.FileDescriptor getFileDescriptor() {
      return org.opennms.features.openconfig.proto.calix.CalixGnmiTunnel.getDescriptor();
    }

    @java.lang.Override
    public com.google.protobuf.Descriptors.ServiceDescriptor getServiceDescriptor() {
      return getFileDescriptor().findServiceByName("gNMITunnel");
    }
  }

  private static final class gNMITunnelFileDescriptorSupplier
      extends gNMITunnelBaseDescriptorSupplier {
    gNMITunnelFileDescriptorSupplier() {}
  }

  private static final class gNMITunnelMethodDescriptorSupplier
      extends gNMITunnelBaseDescriptorSupplier
      implements io.grpc.protobuf.ProtoMethodDescriptorSupplier {
    private final java.lang.String methodName;

    gNMITunnelMethodDescriptorSupplier(java.lang.String methodName) {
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
      synchronized (gNMITunnelGrpc.class) {
        result = serviceDescriptor;
        if (result == null) {
          serviceDescriptor = result = io.grpc.ServiceDescriptor.newBuilder(SERVICE_NAME)
              .setSchemaDescriptor(new gNMITunnelFileDescriptorSupplier())
              .addMethod(getTunnelMethod())
              .build();
        }
      }
    }
    return result;
  }
}
