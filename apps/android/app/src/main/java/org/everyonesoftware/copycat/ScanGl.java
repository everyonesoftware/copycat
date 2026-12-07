package org.everyonesoftware.copycat;

import android.opengl.GLES20;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

final class ScanGl {
    private ScanGl() { }

    static FloatBuffer buffer(int size) {
        return ByteBuffer.allocateDirect(size*Float.BYTES).order(ByteOrder.nativeOrder()).asFloatBuffer();
    }

    static int program(String vertex,String fragment) {
        int vs=shader(GLES20.GL_VERTEX_SHADER,vertex), fs=shader(GLES20.GL_FRAGMENT_SHADER,fragment);
        int program=GLES20.glCreateProgram();
        GLES20.glAttachShader(program,vs);
        GLES20.glAttachShader(program,fs);
        GLES20.glLinkProgram(program);
        GLES20.glDeleteShader(vs);
        GLES20.glDeleteShader(fs);
        int[] status=new int[1];
        GLES20.glGetProgramiv(program,GLES20.GL_LINK_STATUS,status,0);
        if(status[0]==0) throw new IllegalStateException(GLES20.glGetProgramInfoLog(program));
        return program;
    }

    private static int shader(int type,String source) {
        int id=GLES20.glCreateShader(type);
        GLES20.glShaderSource(id,source);
        GLES20.glCompileShader(id);
        int[] status=new int[1];
        GLES20.glGetShaderiv(id,GLES20.GL_COMPILE_STATUS,status,0);
        if(status[0]==0) throw new IllegalStateException(GLES20.glGetShaderInfoLog(id));
        return id;
    }
}
