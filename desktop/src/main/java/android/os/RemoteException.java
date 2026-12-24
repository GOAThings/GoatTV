package android.os;

/** Ver Parcelable: aqui não há outros processos. */
public class RemoteException extends Exception {
    public RemoteException(String message) {
        super(message);
    }
}
