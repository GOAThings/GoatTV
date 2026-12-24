package android.os;

/** Só para as classes do Media3 que passam entre processos no Android; aqui há um só. */
public interface Parcelable {
    int describeContents();

    void writeToParcel(Parcel out, int flags);

    interface Creator<T> {
        T createFromParcel(Parcel source);

        T[] newArray(int size);
    }
}
