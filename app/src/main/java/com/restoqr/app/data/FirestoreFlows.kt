package com.restoqr.app.data

import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.QuerySnapshot
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/** Live Firestore snapshot listener as a Flow; the listener is removed when collection stops. */
fun <T> Query.observe(map: (QuerySnapshot) -> T): Flow<T> = callbackFlow {
    val registration = addSnapshotListener { snapshot, error ->
        if (error != null) close(error)
        else if (snapshot != null) trySend(map(snapshot))
    }
    awaitClose { registration.remove() }
}

fun <T> DocumentReference.observe(map: (DocumentSnapshot) -> T): Flow<T> = callbackFlow {
    val registration = addSnapshotListener { snapshot, error ->
        if (error != null) close(error)
        else if (snapshot != null) trySend(map(snapshot))
    }
    awaitClose { registration.remove() }
}

/** An error whose message is safe to show the user as-is. */
class UserFacingException(message: String) : Exception(message)

/** Firestore wraps exceptions thrown inside transactions, so search the cause chain. */
fun Throwable.userMessage(): String {
    var current: Throwable? = this
    while (current != null) {
        if (current is UserFacingException) return current.message.orEmpty()
        current = current.cause
    }
    return message ?: "Something went wrong"
}
