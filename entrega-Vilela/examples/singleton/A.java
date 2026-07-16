public class A {

    private static A campoX;

    private A() {
    }

    public static A metodoY() {
        if (campoX == null) {
            campoX = new A();
        }
        return campoX;
    }
}
